package com.fueltrack.app.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * BLE（Bluetooth 4.0+）接口的 ELM327 适配器连接（v2.3）。
 *
 * 很多新款 OBD 适配器只有 BLE 透传，没有经典蓝牙串口（SPP），
 * 用 createRfcommSocketToServiceRecord 根本连不上或连上无数据。
 * 这里走 GATT：找到「写入特征 + 通知特征」，开启通知，然后把收到的字节当成串口，
 * 暴露成 InputStream / OutputStream，上层的 ELM327 协议代码完全不用改。
 *
 * 依次尝试常见的 ELM327 BLE 服务组合：
 *   FFF0/FFF1+FFF2（Vlinker、Vgate 等）、FFE0/FFE1（HM-10 及多数国产）、
 *   Nordic UART（6E400001…）、EC00/EC01，最后兜底为「任意可写 + 任意可通知」。
 */
class BleElm(private val ctx: Context, private val address: String) {

    private data class Pipe(
        val write: BluetoothGattCharacteristic,
        val notify: BluetoothGattCharacteristic
    )

    private var gatt: BluetoothGatt? = null
    private var pipe: Pipe? = null
    private val bytes = ArrayDeque<Byte>()
    private val connectLatch = CountDownLatch(1)
    private val serviceLatch = CountDownLatch(1)
    private val readyLatch = CountDownLatch(1)
    private val writeLock = Any()

    @Volatile private var connected = false
    @Volatile private var closed = false
    @Volatile var note: String = ""
        private set

    /** v2.4：链路是否仍然活着（适配器断电后应为 false）。 */
    val isConnected: Boolean
        get() = connected && !closed && gatt != null

    private val availableBytes: Int
        get() = synchronized(bytes) { bytes.size }

    /** 读流：按顺序吐出通知收到的字节；链路断开返回 -1。 */
    val input: InputStream = object : InputStream() {
        override fun read(): Int {
            val deadline = System.currentTimeMillis() + 3000
            while (true) {
                synchronized(bytes) {
                    val head = bytes.pollFirst()
                    if (head != null) return head.toInt() and 0xFF
                }
                if (closed || !connected) return -1
                if (System.currentTimeMillis() > deadline) return -1
                Thread.sleep(4)
            }
        }

        /** v2.5：批量取走缓冲区内容。逐个 read() 会慢上几十倍，容易跟丢帧。 */
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            val deadline = System.currentTimeMillis() + 3000
            while (true) {
                val n = synchronized(bytes) {
                    var i = 0
                    while (i < len) {
                        val head = bytes.pollFirst() ?: break
                        b[off + i] = head
                        i++
                    }
                    i
                }
                if (n > 0) return n
                if (closed || !connected) return -1
                if (System.currentTimeMillis() > deadline) return -1
                Thread.sleep(4)
            }
        }

        override fun available(): Int = availableBytes
    }
    /** 写流：ASCII 命令写入 ELM 的写特征。 */
    val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()))

        override fun write(b: ByteArray) = writeToElm(b)

        override fun write(b: ByteArray, off: Int, len: Int) = writeToElm(b.copyOfRange(off, off + len))
    }

    /** 真正写 GATT 的地方；权限不足由上层 open() 阶段处理，这里统一声明。 */
    @SuppressLint("MissingPermission")
    private fun writeToElm(b: ByteArray) {
        val p = pipe ?: throw IOException("BLE 通道未就绪")
        val g = gatt ?: throw IOException("BLE 未连接")
        if (!connected) throw IOException("BLE 已断开")
        synchronized(writeLock) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeCharacteristic(p.write, b, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                } else {
                    @Suppress("DEPRECATION")
                    run {
                        p.write.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                        p.write.value = b
                        g.writeCharacteristic(p.write)
                    }
                }
            } catch (e: Exception) {
                throw IOException("BLE 写入失败：${e.message}")
            }
        }
        // BLE 栈同一时间只处理一个写操作，命令间留间隔避免丢包。
        // v2.5：克隆 BLE 适配器写太快会直接断链，间隔加大到 60ms。
        Thread.sleep(60)
    }

    @SuppressLint("MissingPermission")
    fun open(timeoutMs: Long = 6000): Boolean {
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: run { note = "系统没有蓝牙适配器"; return false }
        if (!adapter.isEnabled) { note = "蓝牙未打开"; return false }
        val dev = try {
            adapter.getRemoteDevice(address)
        } catch (e: Exception) {
            note = "地址无效：$address"
            return false
        }
        val g = dev.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE)
        gatt = g
        if (!connectLatch.await(timeoutMs, TimeUnit.MILLISECONDS) || !connected) {
            note = note.ifBlank { "BLE 连接超时（设备可能在忙或不是 BLE 透传）" }
            close()
            return false
        }
        if (!g.discoverServices()) {
            note = "无法发现 GATT 服务"
            close()
            return false
        }
        if (!serviceLatch.await(timeoutMs, TimeUnit.MILLISECONDS) || pipe == null) {
            note = note.ifBlank { "该设备没有可用的 ELM 透传特征" }
            close()
            return false
        }
        enableNotify(g, pipe!!.notify)
        if (!readyLatch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            note = note.ifEmpty { "开启通知超时（仍继续尝试读数据）" }
        }
        try {
            // v2.5：很多克隆适配器不接受 512 的 MTU，请求过大会直接断链；185 更稳。
            g.requestMtu(185)
        } catch (e: Exception) {
        }
        return true
    }

    @SuppressLint("MissingPermission")
    fun close() {
        closed = true
        connected = false
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (e: Exception) {
        }
        gatt = null
        pipe = null
        synchronized(bytes) { bytes.clear() }
        connectLatch.countDown()
        serviceLatch.countDown()
        readyLatch.countDown()
    }

    @SuppressLint("MissingPermission")
    private fun enableNotify(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
        try {
            g.setCharacteristicNotification(ch, true)
        } catch (e: Exception) {
            note = "设置通知失败：${e.message}"
            readyLatch.countDown()
            return
        }
        val cccd = ch.getDescriptor(UUID_CCCD)
        if (cccd == null) {
            readyLatch.countDown()
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                run {
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    g.writeDescriptor(cccd)
                }
            }
        } catch (e: Exception) {
            readyLatch.countDown()
        }
    }

    private val callback = object : BluetoothGattCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true
                connectLatch.countDown()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                if (note.isBlank()) note = "BLE 已断开（status=$status）"
                connectLatch.countDown()
                serviceLatch.countDown()
                readyLatch.countDown()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                note = "服务发现失败（status=$status）"
            } else {
                pipe = pickPipe(g)
            }
            serviceLatch.countDown()
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            val p = pipe ?: return
            if (ch.uuid != p.notify.uuid) return
            if (value.isEmpty()) return
            synchronized(bytes) { value.forEach { bytes.addLast(it) } }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            val p = pipe ?: return
            if (ch.uuid != p.notify.uuid) return
            val value = ch.value ?: return
            if (value.isEmpty()) return
            synchronized(bytes) { value.forEach { bytes.addLast(it) } }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid == UUID_CCCD) readyLatch.countDown()
        }
    }

    private fun pickPipe(g: BluetoothGatt): Pipe? {
        val pairs = listOf(
            base("fff0") to (base("fff2") to base("fff1")),
            base("ffe0") to (base("ffe1") to base("ffe1")),
            base("fff0") to (base("fff1") to base("fff1")),
            base("ec00") to (base("ec01") to base("ec01")),
            NUS_SERVICE to (NUS_WRITE to NUS_NOTIFY)
        )
        for ((_, pair) in pairs) {
            val (writeUuid, notifyUuid) = pair
            val w = findChar(g, writeUuid)
            val n = findChar(g, notifyUuid)
            if (w != null && n != null) {
                note = "BLE 透传：写入 ${short(writeUuid)} / 通知 ${short(notifyUuid)}"
                return Pipe(w, n)
            }
        }
        // 兜底：同一服务里找一对「可写 + 可通知」
        g.services?.forEach { service ->
            val chars = service.characteristics ?: return@forEach
            val w = chars.firstOrNull {
                it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
            }
            val n = chars.firstOrNull {
                it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                    BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
            }
            if (w != null && n != null) {
                note = "BLE 通用透传：服务 ${short(service.uuid.toString())} " +
                    "写入 ${short(w.uuid.toString())} / 通知 ${short(n.uuid.toString())}"
                return Pipe(w, n)
            }
        }
        return null
    }

    private fun findChar(g: BluetoothGatt, uuidText: String): BluetoothGattCharacteristic? {
        val target = uuidText.lowercase()
        g.services?.forEach { service ->
            service.characteristics?.forEach { ch ->
                if (ch.uuid.toString().lowercase() == target) return ch
            }
        }
        return null
    }

    private fun base(short16: String): String = "0000$short16-0000-1000-8000-00805f9b34fb"

    private fun short(uuid: String): String {
        val lower = uuid.lowercase()
        return if (lower.startsWith("0000") && lower.endsWith("00805f9b34fb")) {
            lower.substring(4, 8).uppercase()
        } else {
            lower.take(8).uppercase()
        }
    }

    companion object {
        private val UUID_CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val NUS_SERVICE = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
        private const val NUS_WRITE = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
        private const val NUS_NOTIFY = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"
    }
}
