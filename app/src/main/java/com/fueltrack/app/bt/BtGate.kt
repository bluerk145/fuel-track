package com.fueltrack.app.bt

import android.content.Context
import com.fueltrack.app.data.Prefs
import com.fueltrack.app.data.TriggerMode

/**
 * 「指定蓝牙已连接」门控（v1.9）。
 *
 * 开启 autoStartOnBtOnly 后，应用只允许在指定蓝牙连接期间于后台运行：
 * 开机自启、设置页同步启动都会先过这道门；未连接就不在后台常驻，
 * 断连后服务自行退出，等下一次蓝牙连接再由广播拉起。
 */
object BtGate {

    /** 当前模式下的目标设备是否已连接。未选择设备时视为未连接。 */
    fun targetConnected(ctx: Context, prefs: Prefs): Boolean {
        val mode = prefs.mode
        val address = if (mode == TriggerMode.OBD) prefs.obdAddress else prefs.deviceAddress
        if (address.isBlank()) return false
        return try {
            if (mode == TriggerMode.OBD) {
                BluetoothMonitor.isAclConnected(ctx, address)
            } else {
                BluetoothMonitor.isAudioConnected(ctx, address)
            }
        } catch (e: Exception) {
            false
        }
    }

    /** 门控是否生效（开关开着且已选设备）。 */
    fun enforced(prefs: Prefs): Boolean =
        prefs.autoStartOnBtOnly &&
            (if (prefs.mode == TriggerMode.OBD) prefs.obdAddress else prefs.deviceAddress).isNotBlank()

    /** 是否允许在后台常驻：门控关闭，或目标蓝牙已连接。 */
    fun backgroundAllowed(ctx: Context, prefs: Prefs): Boolean =
        !enforced(prefs) || targetConnected(ctx, prefs)
}
