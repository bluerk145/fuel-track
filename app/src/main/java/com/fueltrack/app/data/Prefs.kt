package com.fueltrack.app.data

import android.content.Context
import android.content.SharedPreferences

class Prefs(ctx: Context) {
    private val sp: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("fueltrack", Context.MODE_PRIVATE)

    var mode: TriggerMode
        get() = if (sp.getString("mode", "HANDSFREE") == "OBD") TriggerMode.OBD else TriggerMode.HANDSFREE
        set(v) = sp.edit().putString("mode", v.name).apply()

    var deviceAddress: String
        get() = sp.getString("deviceAddress", "") ?: ""
        set(v) = sp.edit().putString("deviceAddress", v).apply()

    var deviceName: String
        get() = sp.getString("deviceName", "") ?: ""
        set(v) = sp.edit().putString("deviceName", v).apply()

    var obdAddress: String
        get() = sp.getString("obdAddress", "") ?: ""
        set(v) = sp.edit().putString("obdAddress", v).apply()

    var obdName: String
        get() = sp.getString("obdName", "") ?: ""
        set(v) = sp.edit().putString("obdName", v).apply()

    var serviceOn: Boolean
        get() = sp.getBoolean("serviceOn", false)
        set(v) = sp.edit().putBoolean("serviceOn", v).apply()

    var rootAssist: Boolean
        get() = sp.getBoolean("rootAssist", false)
        set(v) = sp.edit().putBoolean("rootAssist", v).apply()

    /** v1.9：只有指定蓝牙已连接时才允许后台运行（开机自启/同步启动都受此门控）。 */
    var autoStartOnBtOnly: Boolean
        get() = sp.getBoolean("autoStartOnBtOnly", true)
        set(v) = sp.edit().putBoolean("autoStartOnBtOnly", v).apply()

    /** 开机后用 Root 辅助静默拉起后台服务，无需打开界面。 */
    var bootAutoStart: Boolean
        get() = sp.getBoolean("bootAutoStart", true)
        set(v) = sp.edit().putBoolean("bootAutoStart", v).apply()

    var tankCapacityLiters: Double
        get() = sp.getFloat("tankCapacityLiters", 50f).toDouble()
        set(v) = sp.edit().putFloat("tankCapacityLiters", v.coerceIn(1.0, 300.0).toFloat()).apply()

    var minIntervalSec: Int
        get() = sp.getInt("minIntervalSec", 2)
        set(v) = sp.edit().putInt("minIntervalSec", v.coerceIn(1, 60)).apply()

    var minMoveMeters: Int
        get() = sp.getInt("minMoveMeters", 5)
        set(v) = sp.edit().putInt("minMoveMeters", v.coerceIn(1, 200)).apply()

    var minAccuracyMeters: Int
        get() = sp.getInt("minAccuracyMeters", 30)
        set(v) = sp.edit().putInt("minAccuracyMeters", v.coerceIn(5, 500)).apply()

    /** 演示模式：无 OBD 硬件时用内置数据跑通诊断、数据流与趋势图。 */
    var demoMode: Boolean
        get() = sp.getBoolean("obdDemoMode", false)
        set(v) = sp.edit().putBoolean("obdDemoMode", v).apply()

    /** 实时数据中勾选的 PID，逗号分隔。 */
    var obdSelectedPids: String
        get() = sp.getString("obdSelectedPids", "") ?: ""
        set(v) = sp.edit().putString("obdSelectedPids", v).apply()
}
