package com.fueltrack.app.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothDevice
import android.content.Context
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections
import java.util.UUID

/**
 * 基于 ELM327 的诊断通道实现（v1.4 起，v1.7 修协议细节）。
 *
 * 与行程记录用的 [Elm327Client] 保持独立：后者只轮询车速/转速/油位，
 * 这里提供故障码、就绪状态、车辆信息、冻结帧、PID 支持探测等诊断能力。
 * BluetoothSocket.setSoTimeout 为 @hide API，只能反射调用。
 */
class ObdLink(
    private val ctx: Context,
    private val address: String
) : ObdChannel {

    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    /** v2.3：BLE 透传链路（适配器只有 BLE 时使用）。 */
    private var ble: BleElm? = null
    private var output: OutputStream? = null
    @Volatile private var opened = false
    private var cachedSupported: Set<Int>? = null

    /** 本轮诊断中 ECU 的负响应说明（7F 服务 错误码），去重后按出现顺序展示。 */
    private val notes = Collections.synchronizedSet(LinkedHashSet<String>())

    override val isDemo: Boolean = false
    /** v2.7：每个 PID 的最近一次原始响应，用来在界面上解释「这项为什么没数据」。 */
    private val rawResponses = java.util.Collections.synchronizedMap(HashMap<Int, String>())

    override fun rawFor(pid: Int): String? = rawResponses[pid]


    override val lastResponseNote: String?
        get() = synchronized(notes) { notes.toList() }.takeIf { it.isNotEmpty() }?.joinToString("；")

    /**
     * v2.4：链路是否真的还活着。
     * 适配器断电时 GATT/串口会静默失效，单纯看 opened 会一直显示「已连接」。
     */
    override fun isOpen(): Boolean {
        if (!opened) return false
        ble?.let { return it.isConnected }
        val sock = socket ?: return false
        return try {
            sock.isConnected
        } catch (e: Exception) {
            false
        }
    }
    /** v2.4：BLE 设备 3 秒内没广播 → 多半已断电/超出范围，直接报错而不是干等。 */
    private fun bleAdvertising(): Boolean = try {
        BleScan(ctx).advertising(address, 3)
    } catch (e: Exception) {
        true // 扫描失败（权限等）时不阻断正常连接流程
    }

    @SuppressLint("MissingPermission")
    override fun open(): Boolean {
        if (opened) return true
        if (address.isBlank()) return false
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: return false
        val enabled = try {
            adapter.isEnabled
        } catch (e: Exception) {
            return false
        }
        if (!enabled) {
            notes.add("手机蓝牙未打开")
            return false
        }
        val dev = try {
            adapter.getRemoteDevice(address)
        } catch (e: Exception) {
            return false
        }
        try {
            adapter.cancelDiscovery()
        } catch (e: Exception) {
        }
        val type = try { dev.type } catch (e: Exception) { BluetoothDevice.DEVICE_TYPE_UNKNOWN }
        // v2.8：参考 Car Scanner（只走 BLE 4.0+）。双模适配器串口通道常常「能聊 AT 但读车报 CAN ERROR」，
        // BLE 通道正常，所以非纯经典设备一律优先 BLE，串口只作兜底。
        val bleFirst = type != BluetoothDevice.DEVICE_TYPE_CLASSIC
        if (bleFirst && !bleAdvertising()) {
            notes.add("适配器未在广播：可能已断电、不在车内或已被其他 App 占用")
            return false
        }
        val order = if (bleFirst) listOf(1, 0) else listOf(0, 1)
        var lastBusError: String? = null
        for (kind in order) {
            val label = if (kind == 0) "经典串口" else "BLE"
            val connectedNow = if (kind == 0) openSpp(dev) else openBle()
            if (!connectedNow) continue
            // v2.6：某条链路连上但 ELM 没回应时，必须继续试下一条链路。
            try {
                initElm()
            } catch (e: Exception) {
                notes.add("$label 已连上但 ELM327 无应答：${e.message ?: ""}")
                close()
                continue
            }
            // v2.7：光连上不算数，得真能读到车。有的适配器串口能通、但走 CAN 时报
            // CAN ERROR，而它的 BLE 通道却是好的 —— 这时必须换链路再试一次。
            val probe = try {
                command("0100", TIMEOUT_CMD)
            } catch (e: Exception) {
                close()
                continue
            }
            rawResponses[0] = shortRaw(probe)
            val bus = busError(probe)
            if (bus != null) {
                lastBusError = bus
                notes.add("$label：车辆总线回报「$bus」，改用另一条链路重试")
                close()
                continue
            }
            opened = true
            return true
        }
        if (lastBusError != null) {
            notes.add(
                "两种链路都试过：适配器在线，但车辆 CAN/K 总线回报「$lastBusError」。" +
                    "请确认点火开关在 ON、OBD 插头插到底；若 Car Scanner 能读，说明本车并非标准 OBD-II。"
            )
        }
        if (notes.isEmpty()) notes.add("经典串口与 BLE 都连不上，检查适配器是否上电/是否已被其他 App 占用")
        return false
    }
    @SuppressLint("MissingPermission")
    private fun openSpp(dev: BluetoothDevice): Boolean {
        val sock = try {
            dev.createRfcommSocketToServiceRecord(UUID.fromString(SPP_UUID))
        } catch (e: Exception) {
            return false
        }
        // v2.4：适配器断电时 sock.connect() 会卡住几十秒，界面就一直「连接中」。
        // 放到带超时的线程里，8 秒没连上就放弃。
        val ok = runWithTimeout(8000) {
            try {
                sock.connect()
                true
            } catch (e: Exception) {
                false
            }
        }
        if (ok != true) {
            try {
                sock.close()
            } catch (e: Exception) {
            }
            notes.add("经典串口 8 秒无响应：适配器可能已断电、不在范围内，或被其他 App 占用")
            close()
            return false
        }
        socket = sock
        input = try { sock.inputStream } catch (e: Exception) { null }
        output = try { sock.outputStream } catch (e: Exception) { null }
        if (input == null || output == null) {
            try {
                sock.close()
            } catch (e: Exception) {
            }
            close()
            return false
        }
        notes.add("链路：经典蓝牙串口（SPP）")
        try {
            val m = sock.javaClass.getMethod("setSoTimeout", Int::class.javaPrimitiveType)
            m.invoke(sock, 3000)
        } catch (e: Exception) {
        }
        return true
    }

    /** 在后台线程跑一段阻塞代码，超时返回 null（线程会被丢弃但不再影响界面）。 */
    private fun <T> runWithTimeout(timeoutMs: Long, block: () -> T): T? {
        var result: T? = null
        val t = Thread {
            result = try {
                block()
            } catch (e: Exception) {
                null
            }
        }
        t.isDaemon = true
        t.start()
        t.join(timeoutMs)
        return result
    }

    /** v2.3：BLE（Bluetooth 4.0+）透传适配器走 GATT。 */
    private fun openBle(): Boolean {
        val link = BleElm(ctx, address)
        if (!link.open()) {
            notes.add(link.note.ifBlank { "BLE 连接失败" })
            return false
        }
        ble = link
        input = link.input
        output = link.output
        notes.add(link.note.ifBlank { "链路：BLE" })
        return true
    }

    override fun close() {
        ecuResponding = false
        probeAttempts = 0
        protocolRaw = null
        opened = false
        try {
            socket?.close()
        } catch (e: Exception) {
        }
        try { ble?.close() } catch (e: Exception) { }
        ble = null
        socket = null
        input = null
        output = null
        cachedSupported = null
        notes.clear()
    }

    override fun clearNotes() {
        notes.clear()
    }

    private fun initElm() {
        // v2.6：初始化必须快。协议探测很慢（克隆适配器要 10s+），
        // 放在这里会把整个 connect 拖到 25 秒以上，然后被外层超时掐断 →
        // 表现「连上几秒又断」。现在只做必要的 AT 设置，协议在诊断/轮询时按需探测。
        initCommand("ATZ", 2500)
        initCommand("ATE0", 1000)
        initCommand("ATL0", 1000)
        initCommand("ATH0", 1000)
        initCommand("ATS1", 1000)
        initCommand("ATSP0", 1200)
    }
    private fun initCommand(cmd: String, timeoutMs: Int) {
        if (!command(cmd, timeoutMs).contains('>')) throw IOException("ELM327 初始化失败")
    }

    private fun command(cmd: String, timeoutMs: Int): String {
        // v2.5：发命令前先清掉上一轮残留的字节。
        // BLE 透传没有流控，一次超时留下的响应会让后面每条命令都读到「上一条的结果」，
        // 表现就是协议名变成一串 PID 位图、电压变成 41.00V、支持 PID 忽多忽少。
        settleBeforeCommand()
        drainInput()
        write(cmd)
        return readUntilPrompt(timeoutMs)
    }

    /** v2.8：命令之间留 40ms 间隔，BLE 适配器对速率敏感。 */
    private fun settleBeforeCommand() {
        try {
            Thread.sleep(40)
        } catch (e: Exception) {
        }
    }

    /** 丢掉输入缓冲里已经到达的残留字节（不阻塞）。 */
    private fun drainInput() {
        val inp = input ?: return
        try {
            var guard = 0
            while (inp.available() > 0 && guard < 512) {
                val n = inp.read(ByteArray(minOf(inp.available(), 256)))
                if (n <= 0) break
                guard++
            }
        } catch (e: Exception) {
        }
    }

    private fun write(cmd: String) {
        val out = output ?: throw IOException("OBD 输出流不可用")
        out.write("$cmd\r".toByteArray())
        out.flush()
    }

    private fun readUntilPrompt(timeoutMs: Int): String {
        val inp = input ?: throw IOException("OBD 输入流不可用")
        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val available = try {
                inp.available()
            } catch (e: Exception) {
                throw IOException("OBD 连接已断开")
            }
            if (available > 0) {
                val buf = ByteArray(available)
                val n = inp.read(buf)
                if (n < 0) throw IOException("OBD 连接已断开")
                sb.append(String(buf, 0, n))
                if (sb.contains('>')) break
            } else {
                Thread.sleep(10)
            }
        }
        // v2.5：超时没等到提示符，说明这条命令的响应可能晚到，先丢干净再返回，
        // 否则它会污染下一条命令。
        if (!sb.contains('>')) drainInput()
        return sb.toString()
    }
    override fun adapterInfo(): AdapterInfo {
        if (!opened) return AdapterInfo()
        val version = try {
            textResponse(command("ATI", TIMEOUT_CMD))
        } catch (e: Exception) {
            null
        }
        val protocol = try {
            textResponse(command("ATDP", TIMEOUT_CMD))
        } catch (e: Exception) {
            null
        }
        // v2.4：如果自动探测没谈上，就报告实际使用的强制协议或“未识别”。
        val shown = when {
            ecuResponding -> protocol?.ifBlank { protocolRaw }
            protocolRaw != null -> protocolRaw
            else -> protocol
        }
        return AdapterInfo(
            version = version?.ifBlank { null },
            protocolName = shown?.ifBlank { null },
            ecuResponding = ecuResponding
        )
    }

    // ---- v2.4：协议探测与 ECU 响应状态 ----
    /** 命令等待时间：克隆适配器 + BLE 比原来的 1.5 s 慢得多。 */
    private val TIMEOUT_CMD = 5000
    /** 首次 01xx 会触发 AUTO 协议探测，给足 10 s。 */
    private val TIMEOUT_PROBE = 10000
    /** 强制协议后单次试探的超时（只需等一帧）。 */
    private val TIMEOUT_FORCE = 3000

    @Volatile private var ecuResponding = false
    @Volatile private var protocolRaw: String? = null

    /** v2.4：本轮连接已探测次数（有上限，避免反复空等）。 */
    private var probeAttempts = 0

    /**
     * v2.4：自动协议探测（ATSP0）在克隆适配器上常要好几秒，
     * 原来给 2 秒就放弃 → 「适配器连上了、支持 PID 却是 0 个」。
     * 策略：先长超时试 AUTO；失败再按常见协议强制（多数车 SP6）；
     * 全不通则明确报「ECU 无响应」，与「适配器没连上」区分开。
     */
    private fun probeProtocol(): Boolean {
        if (ecuResponding) return true
        // 每次连接最多试 2 轮，避免用户点「开始检测」时反复空等 20 多秒。
        if (probeAttempts >= 2) return false
        probeAttempts++
        if (tryBitmap(TIMEOUT_PROBE) != null) {
            ecuResponding = true
            protocolRaw = try {
                textResponse(command("ATDPN", TIMEOUT_CMD))?.trim()
            } catch (e: Exception) {
                null
            }
            notes.add("协议：AUTO 探测成功（${protocolRaw ?: "?"}）")
            return true
        }
        val candidates = listOf(
            "6" to "ISO 15765-4 CAN 11/500",
            "7" to "ISO 15765-4 CAN 29/500",
            "8" to "ISO 15765-4 CAN 11/250",
            "3" to "ISO 9141-2",
            "5" to "ISO 14230-4 KWP"
        )
        for ((p, name) in candidates) {
            try {
                command("ATSP$p", 2000)
            } catch (e: Exception) {
                continue
            }
            if (tryBitmap(TIMEOUT_FORCE) != null) {
                ecuResponding = true
                protocolRaw = "SP$p（$name）"
                notes.add("协议：自动探测未成功，已强制为 SP$p（$name）")
                return true
            }
        }
        protocolRaw = "未识别（ECU 无响应）"
        notes.add(
            "ECU 无响应：适配器正常（AT 命令能回），但车辆没回 0100。" +
                "确认点火开关在 ON、OBD 插头插到底；克隆适配器有时只认强制协议。"
        )
        try {
            command("ATSP0", 2000)
        } catch (e: Exception) {
        }
        return false
    }

    /** 用给定超时读一次 0100 位图，成功返回 4 字节以上负载。 */
    private fun tryBitmap(timeoutMs: Int): IntArray? = try {
        payloadAfter("4100", command("0100", timeoutMs))?.takeIf { it.size >= 4 }
    } catch (e: Exception) {
        null
    }

    override fun supportedPids(): Set<Int> {
        cachedSupported?.let { return it }
        if (!opened) return emptySet()
        // v2.4：先确保协议已跟 ECU 谈上，否则 0100 永远拿不到位图。
        probeProtocol()
        val out = mutableSetOf<Int>()
        for (base in intArrayOf(0x00, 0x20, 0x40)) {
            val hex = "%02X".format(base)
            val payload = try {
                payloadAfter("41$hex", command("01$hex", TIMEOUT_CMD))
            } catch (e: Exception) {
                null
            }
            if (payload == null || payload.size < 4) continue
            // v2.8：位图读到了就说明 ECU 在回话，不能让界面同时显示「ECU 无响应」。
            ecuResponding = true
            for (i in 0 until 32) {
                val byte = payload[i / 8]
                if (((byte shr (7 - i % 8)) and 1) == 1) out += base + i + 1
            }
        }
        cachedSupported = out
        return out
    }

    override fun readDtc(kind: DtcKind): List<DtcCode> {
        if (!opened) return emptyList()
        val cmd: String
        val prefix: String
        when (kind) {
            DtcKind.STORED -> {
                cmd = "03"
                prefix = "43"
            }
            DtcKind.PENDING -> {
                cmd = "07"
                prefix = "47"
            }
            DtcKind.PERMANENT -> {
                cmd = "0A"
                prefix = "4A"
            }
        }
        val payload = try {
            payloadAfter(prefix, command(cmd, TIMEOUT_CMD))
        } catch (e: Exception) {
            null
        } ?: return emptyList()

        if (payload.isEmpty()) return emptyList()
        // 模式 03/07/0A 的响应结构固定为「数量 + N 组两字节」：
        // 第一个字节无条件当数量丢弃，再按数量截断；数量与实际长度不符时（部分克隆固件不带数量）
        // 退回「全部当码对」的方式，避免整体错位解出假码。
        val body = payload.drop(1)
        val expected = payload[0] * 2
        val data = if (expected in 2..body.size) body.take(expected) else body

        val out = mutableListOf<DtcCode>()
        var i = 0
        while (i + 1 < data.size) {
            val b1 = data[i]
            val b2 = data[i + 1]
            if (b1 != 0 || b2 != 0) {
                val code = decodeDtc(b1, b2)
                out += DtcCode(code, DtcDescriptions.describe(code), kind)
            }
            i += 2
        }
        return out
    }

    override fun clearDtc(): Boolean {
        if (!opened) return false
        return try {
            notes.clear()
            dataBytes(command("04", 5000)).firstOrNull() == 0x44
        } catch (e: Exception) {
            false
        }
    }

    override fun readiness(): ReadinessStatus? {
        if (!opened) return null
        val payload = try {
            payloadAfter("4101", command("0101", TIMEOUT_CMD))
        } catch (e: Exception) {
            null
        } ?: return null
        if (payload.size < 4) return null
        return decodeReadiness(payload[0], payload[1], payload[2], payload[3])
    }

    override fun vehicleInfo(): VehicleInfo {
        if (!opened) return VehicleInfo()
        val supported = supportedPids()
        val vin = readAsciiValue("0902", "4902", 17)
        val calibration = readAsciiValue("0904", "4904", 4)
        val cvn = readCvn()
        val standard = try {
            payloadAfter("411C", command("011C", TIMEOUT_CMD))?.getOrNull(0)?.let { obdStandardName(it) }
        } catch (e: Exception) {
            null
        }
        return VehicleInfo(
            vin = vin,
            calibrationId = calibration,
            cvn = cvn,
            obdStandard = standard,
            supportedPidCount = supported.size
        )
    }

    override fun freezeFrame(): FreezeFrame {
        if (!opened) return FreezeFrame()
        val frameDtc = try {
            // 模式 02 必须带帧号字节：02 02 00
            val p = payloadAfter("4202", command("020200", TIMEOUT_CMD))
            if (p != null && p.size >= 3) decodeDtc(p[1], p[2]) else null
        } catch (e: Exception) {
            null
        }
        return FreezeFrame(
            dtc = frameDtc,
            rpm = readFreezePid(0x0C)?.toInt(),
            speedKmh = readFreezePid(0x0D)?.toInt(),
            coolantC = readFreezePid(0x05)?.toInt(),
            loadPct = readFreezePid(0x04)
        )
    }

    override fun readPid(pid: Int): Double? {
        if (!opened) return null
        return try {
            val hex = "%02X".format(pid)
            val raw = command("01$hex", TIMEOUT_CMD)
            rawResponses[pid] = shortRaw(raw)
            val payload = payloadAfter("41$hex", raw) ?: return null
            if (payload.isEmpty()) return null
            PidDecoder.decode(pid, payload)
        } catch (e: Exception) {
            null
        }
    }

    /** v2.7：把原始响应压成一行短文本，便于界面显示 NO DATA / CAN ERROR / 7F 01 12。 */
    private fun shortRaw(resp: String): String {
        val lines = resp.replace(">", "")
            .split('\r', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return "无响应（超时）"
        val joined = lines.joinToString(" | ")
        return if (joined.length > 44) joined.take(42) + "…" else joined
    }

    /** v2.7：总线级错误说明链路拿不到车辆数据，要换链路重试，而不是判「车不支持」。 */
    private fun busError(resp: String): String? {
        val u = resp.uppercase()
        return when {
            u.contains("CAN ERROR") -> "CAN ERROR"
            u.contains("BUS INIT") -> "BUS INIT 错误"
            u.contains("UNABLE TO CONNECT") -> "UNABLE TO CONNECT"
            u.contains("BUS BUSY") -> "BUS BUSY"
            else -> null
        }
    }


    override fun readVoltage(): Double? {
        if (!opened) return null
        // v2.5：只有 ECU 真的有响应时才用 0142；否则 42 这个十六进制值会被当成 42V。
        if (ecuResponding) readPid(0x42)?.takeIf { it in 6.0..18.0 }?.let { return it }
        return try {
            notes.add("电压来源：适配器 ATRV（ECU 0142 无响应）")
            val resp = command("ATRV", TIMEOUT_CMD)
            // 只认 "12.6V" 这种带小数点的电压值，并且必须在合理区间内。
            Regex("(\\d{1,2}\\.\\d)\\s*V", RegexOption.IGNORE_CASE)
                .find(resp)?.groupValues?.get(1)?.toDoubleOrNull()
                ?.takeIf { it in 6.0..18.0 }
        } catch (e: Exception) {
            null
        }
    }
    private fun readFreezePid(pid: Int): Double? {
        return try {
            val hex = "%02X".format(pid)
            // 模式 02 必须带帧号字节：02 <PID> 00
            val payload = payloadAfter("42$hex", command("02${hex}00", TIMEOUT_CMD)) ?: return null
            // 响应首字节是帧号，剩余数据与模式 01 相同。
            if (payload.size < 2) null
            else PidDecoder.decode(pid, payload.copyOfRange(1, payload.size))
        } catch (e: Exception) {
            null
        }
    }

    private fun readAsciiValue(cmd: String, prefix: String, minLength: Int): String? {
        val payload = try {
            payloadAfter(prefix, command(cmd, 3000))
        } catch (e: Exception) {
            null
        } ?: return null
        val text = payload.joinToString("") { b ->
            if (b in 0x20..0x7E) b.toChar().toString() else " "
        }
        val match = Regex("[A-Za-z0-9*\\-]{$minLength,}").find(text) ?: return null
        return match.value
    }

    private fun readCvn(): String? {
        val payload = try {
            payloadAfter("4906", command("0906", 3000))
        } catch (e: Exception) {
            null
        } ?: return null
        var data = payload.toList()
        if (data.size > 4 && data.first() == 1) data = data.drop(1)
        val cvn = data.take(4).joinToString("") { "%02X".format(it) }
        return cvn.ifBlank { null }
    }

    private fun textResponse(resp: String): String =
        resp.replace(">", "")
            .split('\r', '\n')
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.equals("ATI", true) && !line.equals("ATDP", true) &&
                    // v2.5：这些是状态行，不是内容。以前它们会被当成「适配器型号」显示出来。
                    !line.equals("OK", true) &&
                    !line.uppercase().startsWith("SEARCHING") &&
                    !line.uppercase().startsWith("BUS INIT") &&
                    !line.uppercase().startsWith("CAN ERROR") &&
                    !line.equals("NO DATA", true) &&
                    !line.equals("?", true)
            }
            .joinToString(" ")

    /**
     * 把 ELM327 返回内容拆成十六进制字节。
     * 去掉行首的帧序号（如 "0:"、"7E8:"），并过滤非数据行。
     */
    private fun dataBytes(resp: String): List<Int> {
        // v2.4：改用 ElmFrames 统一解析。原来「只留偶数长度纯十六进制行」的写法，
        // 遇到没吃掉 ATH0 的适配器（回来 7E8 03 41 0D 32，12 位奇数）会整行丢弃，
        // 于是出现「适配器连上了、支持 PID 0 个 / 故障码 0 个」。
        return ElmFrames.bytesOf(resp)
    }

    /** 返回指定前缀之后的十六进制负载字节；负响应（7F）会记下原因并返回 null。 */
    private fun payloadAfter(prefix: String, resp: String): IntArray? {
        val bytes = dataBytes(resp)
        if (bytes.isEmpty()) return null
        if (bytes.size >= 3 && bytes[0] == 0x7F) {
            notes.add(negativeNote(bytes[1], bytes[2]))
            return null
        }
        val hex = bytes.joinToString("") { "%02X".format(it) }
        val index = hex.indexOf(prefix)
        if (index < 0) return null
        // v2.8：能解析出目标前缀，说明 ECU 确实回了数据。
        ecuResponding = true
        val after = hex.substring(index + prefix.length)
        return after.chunked(2).mapNotNull { it.toIntOrNull(16) }.toIntArray()
    }

    /** SAE J1979 负响应码释义，用于区分「不支持」与「没读到」。 */
    private fun negativeNote(service: Int, code: Int): String {
        val reason = when (code) {
            0x10 -> "一般拒绝"
            0x11 -> "该服务不支持"
            0x12 -> "子功能或参数不支持"
            0x13 -> "请求长度或格式错误"
            0x21 -> "暂时不能执行"
            0x22 -> "当前条件不满足"
            0x24 -> "请求序列错误"
            0x31 -> "请求超出范围"
            0x33 -> "安全访问未通过"
            0x35 -> "点火开关未接通"
            0x78 -> "响应挂起（ECU 仍在处理）"
            else -> "错误码 0x%02X".format(code)
        }
        return "ECU 拒绝 %02X：%s".format(service, reason)
    }

    private companion object {
        const val SPP_UUID = "00001101-0000-1000-8000-00805F9B34FB"
    }
}
