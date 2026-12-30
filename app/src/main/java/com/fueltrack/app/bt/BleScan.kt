package com.fueltrack.app.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * BLE 扫描（v2.3）。
 *
 * BLE 型 OBD 适配器大多不需要在系统里配对，因此不会出现在「已配对设备」列表里，
 * 只能现扫。这里扫若干秒，按信号强度排序返回。
 */
class BleScan(private val ctx: Context) {

    data class Item(val address: String, val name: String, val rssi: Int) {
        val label: String
            get() = if (name.isBlank()) "$address（未命名）" else "$name · $address"
    }

    @SuppressLint("MissingPermission")
    suspend fun scan(seconds: Int = 8): List<Item> = withContext(Dispatchers.IO) {
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: return@withContext emptyList()
        if (!adapter.isEnabled) return@withContext emptyList()
        val scanner = adapter.bluetoothLeScanner ?: return@withContext emptyList()
        val found = LinkedHashMap<String, Item>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                val dev = result?.device ?: return
                val name = try {
                    dev.name ?: result.scanRecord?.deviceName ?: ""
                } catch (e: Exception) {
                    ""
                }
                val address = try { dev.address } catch (e: Exception) { return }
                found[address] = Item(address, name, result.rssi)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>?) {
                results?.forEach { onScanResult(0, it) }
            }
        }
        try {
            scanner.startScan(callback)
        } catch (e: Exception) {
            return@withContext emptyList()
        }
        delay((seconds.coerceIn(3, 20)) * 1000L)
        try {
            scanner.stopScan(callback)
        } catch (e: Exception) {
        }
        found.values.sortedByDescending { it.rssi }
    }

    /** v2.4：只判断某个 MAC 是否还在广播（断电的适配器会立刻停止广播）。 */
    @SuppressLint("MissingPermission")
    fun advertising(target: String, seconds: Int = 3): Boolean {
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: return true
        if (!adapter.isEnabled) return true
        val scanner = adapter.bluetoothLeScanner ?: return true
        val seen = java.util.concurrent.atomic.AtomicBoolean(false)
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                val addr = try { result?.device?.address } catch (e: Exception) { null }
                if (addr != null && addr.equals(target, true)) seen.set(true)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>?) {
                results?.forEach { onScanResult(0, it) }
            }
        }
        try {
            scanner.startScan(cb)
        } catch (e: Exception) {
            return true
        }
        val deadline = System.currentTimeMillis() + seconds.coerceIn(1, 10) * 1000L
        while (System.currentTimeMillis() < deadline && !seen.get()) {
            try {
                Thread.sleep(100)
            } catch (e: Exception) {
                break
            }
        }
        try {
            scanner.stopScan(cb)
        } catch (e: Exception) {
        }
        return seen.get()
    }
}
