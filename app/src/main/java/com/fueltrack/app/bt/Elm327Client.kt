package com.fueltrack.app.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

data class ObdData(
    val connected: Boolean = false,
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val fuelLevelPct: Double? = null,
    val mafGps: Double? = null,
    val fuelRateLph: Double? = null,
    val err: String = "",
    /** v2.3：链路/协议的说明，便于判断“连上了为什么没数据”。 */
    val note: String = ""
)

class Elm327Client(
    private val ctx: Context,
    private val address: String,
    private val onData: (ObdData) -> Unit
) {
    private var socket: BluetoothSocket? = null
    private var ble: BleElm? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    @Volatile private var running = false
    /** v2.3：最近一次链路的说明（SPP / BLE 服务），用于界面提示。 */
    @Volatile var transportNote: String = ""
        private set

    /** v2.3：最近一次解析/负响应说明（用于解释为什么没有数据）。 */
    @Volatile private var note: String = ""

    /** v2.4：0100 首次读会触发协议探测，给足 12 秒。 */
    private val PROBE_TIMEOUT = 12000

    fun start(parent: CoroutineScope) {
        if (running) return
        running = true
        parent.launch(Dispatchers.IO) { loop() }
    }

    fun stop() {
        running = false
        closeSocket()
    }

    private suspend fun loop() {
        var backoff = 1000L
        while (running) {

            if (!connect()) {
                onData(ObdData(err = transportNote.ifBlank { "OBD 连接失败" }))
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(15000L)
                continue
            }
            try {
                initElm()
                backoff = 1000L
                onData(ObdData(connected = true, note = linkNote()))
                var emptyReplies = 0
                while (running) {
                    val speed = queryPid("010D")?.let { parseHex2(it) }
                    val rpmRaw = queryPid("010C")?.let { parseHex4(it) }
                    val fuel = queryPid("012F")?.let { parseHex2(it) }
                    // v1.8：油耗分析用的两个 PID，不支持时返回 null，不影响行程记录。
                    val mafRaw = queryPid("0110")?.let { parseHex4(it) }
                    val rateRaw = queryPid("015E")?.let { parseHex4(it) }
                    emptyReplies = if (speed == null && rpmRaw == null && fuel == null &&
                        mafRaw == null && rateRaw == null
                    ) emptyReplies + 1 else 0
                    // v2.5：连续无数据先做一次「软重连」（清缓冲 + 重新谈协议），
                    // 不要直接断开重连 —— 那样界面会一会儿断一会儿连，还容易把适配器搞掉线。
                    if (emptyReplies in 3..5) {
                        onData(ObdData(connected = true, err = emptyReason()))
                        drainInput()
                        try {
                            initElm()
                        } catch (e: Exception) {
                        }
                        continue
                    }
                    if (emptyReplies >= 6) throw IOException(emptyReason())
                    onData(
                        ObdData(
                            connected = true,
                            speedKmh = speed,
                            rpm = rpmRaw?.let { it / 4 },
                            fuelLevelPct = fuel?.let { it * 100.0 / 255.0 },
                            mafGps = mafRaw?.let { it / 100.0 },
                            fuelRateLph = rateRaw?.let { it / 20.0 }
                        )
                    )
                    delay(1000)
                }
            } catch (e: Exception) {
                closeSocket()
                if (running) onData(ObdData(err = e.message ?: "OBD 连接中断"))
                if (running) delay(backoff)
                backoff = (backoff * 2).coerceAtMost(15000L)
            }

    }
    }
    /** 连续没有数据时，把链路、协议和最后一条拒绝响应一起报出来，方便定位。 */
    private fun emptyReason(): String {
        val parts = mutableListOf("OBD 连续无响应")
        if (transportNote.isNotBlank()) parts += transportNote
        if (protocolNote.isNotBlank()) parts += "协议 $protocolNote"
        if (note.isNotBlank()) parts += note
        return parts.joinToString(" · ")
    }

    /** 链路 + 协议说明，一行字让用户知道现在是怎么连上的、用的哪套协议。 */
    private fun linkNote(): String {
        val link = transportNote.ifBlank { "已连接" }
        val proto = protocolNote.ifBlank { "协议未回报" }
        return "$link · $proto"
    }

    @SuppressLint("MissingPermission")
    private fun connect(): Boolean {
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: run { transportNote = "系统没有蓝牙适配器"; return false }
        if (address.isBlank()) { transportNote = "未选择 OBD 设备"; return false }
        try { if (!adapter.isEnabled) { transportNote = "蓝牙未打开"; return false } } catch (e: Exception) {
            transportNote = "蓝牙权限不足"
            return false
        }
        val dev = try { adapter.getRemoteDevice(address) } catch (e: Exception) {
            transportNote = "设备地址无效"
            return false
        }
        try { adapter.cancelDiscovery() } catch (e: Exception) { }
        val type = try { dev.type } catch (e: Exception) { BluetoothDevice.DEVICE_TYPE_UNKNOWN }
        // v2.3：BLE 专用适配器先走 GATT；其余先试经典串口，失败再退 BLE。
        // v2.8：参考 Car Scanner（只走 BLE 4.0+）。双模适配器串口通道常常「能聊 AT 但读车报 CAN ERROR」，
        // BLE 通道正常，所以非纯经典设备一律优先 BLE，串口只作兜底。
        val bleFirst = type != BluetoothDevice.DEVICE_TYPE_CLASSIC
        val order = if (bleFirst) listOf(1, 0) else listOf(0, 1)
        order.forEach { kind ->
            val ok = if (kind == 0) openSpp(dev) else openBle()
            if (ok) return true
        }
        if (transportNote.isBlank()) transportNote = "经典串口与 BLE 都连不上"
        return false
    }

    @SuppressLint("MissingPermission")
    private fun openSpp(dev: BluetoothDevice): Boolean {
        val sock = try {
            dev.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
        } catch (e: Exception) {
            return false
        }
        try {
            sock.connect()
            socket = sock
            input = sock.inputStream
            output = sock.outputStream
            transportNote = "经典蓝牙串口（SPP）"
        } catch (e: Exception) {
            try { sock.close() } catch (e2: Exception) { }
            closeSocket()
            return false
        }
        try {
            val m = sock.javaClass.getMethod("setSoTimeout", Int::class.javaPrimitiveType)
            m.invoke(sock, 3000)
        } catch (e: Exception) {
        }
        return true
    }

    /** BLE 透传（Bluetooth 4.0+ 适配器），把 GATT 的收发包装成流。 */
    private fun openBle(): Boolean {
        val link = BleElm(ctx, address)
        if (!link.open()) {
            transportNote = link.note.ifBlank { "BLE 连接失败" }
            return false
        }
        ble = link
        input = link.input
        output = link.output
        transportNote = link.note.ifBlank { "BLE 透传" }
        return true
    }

    private fun closeSocket() {
        try { socket?.close() } catch (e: Exception) { }
        socket = null
        try { ble?.close() } catch (e: Exception) { }
        ble = null
        input = null
        output = null
    }

    /**
     * v2.4：BLE/克隆适配器上，AUTO 探测常要好几秒。先长超时试一次，
     * 不行就按常见协议强制（多数车 SP6），否则会一直「连上但没数据」。
     */
    private fun probeProtocol() {
        if (tryBitmap(PROBE_TIMEOUT)) {
            protocolNote = bestEffortRead("ATDPN\r", 3000)
            return
        }
        val forced = listOf("6", "7", "8", "3", "5")
        for (p in forced) {
            try {
                bestEffort("ATSP$p\r", 2500)
            } catch (e: Exception) {
                continue
            }
            if (tryBitmap(PROBE_TIMEOUT)) {
                protocolNote = "SP$p（强制）"
                note = "自动探测失败，已强制协议 SP$p"
                return
            }
        }
        note = "ECU 无响应：适配器正常，但车辆没回 0100（检查点火 ON / 插头）"
        try {
            bestEffort("ATSP0\r", 2500)
        } catch (e: Exception) {
        }
    }

    private fun tryBitmap(timeoutMs: Int): Boolean {
        return try {
            val resp = bestEffortRead("0100\r", timeoutMs)
            val data = ElmFrames.dataFor(resp, "41", "00")
            data != null && data.length >= 8
        } catch (e: Exception) {
            false
        }
    }
    /**
     * v2.3：初始化补上关头 + 关回声 + 自适应定时。
     * 原来只发了 ATE0/ATL0/ATSP0，ELM 默认 ATH1（带头），回来的 7E8 03 41 0D 00
     * 会被当成没数据 —— 这正是一堆车“连上了却没数据”的根源。
     */
    private fun initElm() {
        initCommand("ATZ\r", 3000)
        initCommand("ATE0\r", 1000)
        initCommand("ATL0\r", 1000)
        initCommand("ATH0\r", 1000)
        initCommand("ATS1\r", 1000)
        initCommand("ATSP0\r", 2000)
        // 慢 ECU / 老适配器更容易超时，先关自适应定时再固定较长的等待。
        bestEffort("ATAT1\r", 1000)
        // v2.4：初始化完立刻把协议谈好，避免后面每条 PID 都卡在自动探测上。
        probeProtocol()
        protocolNote = bestEffortRead("ATDPN\r", 1500)
    }

    @Volatile private var protocolNote: String = ""
        private set

    /** 允许失败的初始化命令（部分克隆适配器不认识）。 */
    private fun bestEffort(cmd: String, timeoutMs: Int) {
        try {
            writeCmd(cmd)
            readUntilPrompt(timeoutMs)
        } catch (e: Exception) {
        }
    }

    private fun bestEffortRead(cmd: String, timeoutMs: Int): String = try {
        writeCmd(cmd)
        readUntilPrompt(timeoutMs).replace("\r", "").replace("\n", "").trim().trim('>').trim()
    } catch (e: Exception) {
        ""
    }

    private fun initCommand(cmd: String, timeoutMs: Int) {
        writeCmd(cmd)
        if (!readUntilPrompt(timeoutMs).contains('>')) throw IOException("ELM327 初始化失败")
    }

    private fun writeCmd(cmd: String) {
        // v2.5：发命令前先清掉残留字节，否则超时后迟到的响应会污染下一条命令，
        // 表现为协议/电压/数据全乱，随后连「连续无数据」都误判。
        settleBeforeCommand()
        drainInput()
        val out = output ?: throw IOException("OBD 输出流不可用")
        out.write(cmd.toByteArray())
        out.flush()
    }

    /** v2.8：命令之间留 40ms 间隔，避免 BLE 丢包与总线误报。 */
    private fun settleBeforeCommand() {
        try {
            Thread.sleep(40)
        } catch (e: Exception) {
        }
    }

    private fun drainInput() {
        val inp = input ?: return
        try {
            var guard = 0
            while (inp.available() > 0 && guard < 512) {
                if (inp.read() < 0) break
                guard++
            }
        } catch (e: Exception) {
        }
    }

    private fun readUntilPrompt(timeoutMs: Int): String {
        val inp = input ?: throw IOException("OBD 输入流不可用")
        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (inp.available() > 0) {
                val b = inp.read()
                if (b < 0) throw IOException("OBD 连接已断开")
                sb.append(b.toChar())
                if (b.toChar() == '>') break
            } else {
                Thread.sleep(10)
            }
        }
        if (!sb.contains('>')) drainInput()
        return sb.toString()
    }
    /**
     * 读一个 PID，返回数据字节（十六进制，已去掉 41 xx）。
     * v2.3：改用 [ElmFrames] 解析，兼容带头（7E8…）与多帧（0:…）响应；
     * 首次查不到时再等一会重试一次，慢车/克隆适配器不至于一上来就“没数据”。
     */
    private fun queryPid(pid: String): String? {
        val expectService = "4" + (pid.firstOrNull()?.toString() ?: "")
        val pidBytes = pid.drop(1)
        listOf(4000, 5000).forEach { wait ->
            writeCmd("$pid\r")
            val resp = readUntilPrompt(wait)
            ElmFrames.dataFor(resp, expectService, pidBytes)?.let { data ->
                if (data.isNotBlank()) return data
            }
            ElmFrames.negative(resp)?.let { note = it }
        }
        return null
    }

    private fun parseHex2(hex: String): Int? {
        if (hex.length < 2) return null
        return hex.take(2).toIntOrNull(16)
    }

    private fun parseHex4(hex: String): Int? {
        if (hex.length < 4) return null
        return hex.take(4).toIntOrNull(16)
    }
}
