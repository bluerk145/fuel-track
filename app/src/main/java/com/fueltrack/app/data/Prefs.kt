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

    var minIntervalSec: Int
        get() = sp.getInt("minIntervalSec", 2)
        set(v) = sp.edit().putInt("minIntervalSec", v.coerceIn(1, 60)).apply()

    var minMoveMeters: Int
        get() = sp.getInt("minMoveMeters", 5)
        set(v) = sp.edit().putInt("minMoveMeters", v.coerceIn(1, 200)).apply()

    var minAccuracyMeters: Int
        get() = sp.getInt("minAccuracyMeters", 30)
        set(v) = sp.edit().putInt("minAccuracyMeters", v.coerceIn(5, 500)).apply()
}
