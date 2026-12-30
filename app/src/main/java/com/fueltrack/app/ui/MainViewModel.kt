package com.fueltrack.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fueltrack.app.data.FillUp
import com.fueltrack.app.data.Prefs
import com.fueltrack.app.data.Repository
import com.fueltrack.app.data.Stats
import com.fueltrack.app.data.Trip
import com.fueltrack.app.data.TriggerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Application = app
    val repo = Repository(app)
    val prefs = Prefs(app)

    private val _fillUps = MutableStateFlow<List<FillUp>>(emptyList())
    val fillUps: StateFlow<List<FillUp>> = _fillUps

    private val _trips = MutableStateFlow<List<Trip>>(emptyList())
    val trips: StateFlow<List<Trip>> = _trips

    private val _stats = MutableStateFlow(Stats())
    val stats: StateFlow<Stats> = _stats

    private val _settingsTick = MutableStateFlow(0)
    val settingsTick: StateFlow<Int> = _settingsTick

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                Triple(repo.allFillUps(), repo.allTrips(), repo.stats())
            }
            _fillUps.value = data.first
            _trips.value = data.second
            _stats.value = data.third
            _settingsTick.value = _settingsTick.value + 1
        }
    }

    fun addFillUp(odometerKm: Double, liters: Double, pricePerLiter: Double, fuelType: String, note: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.addFillUp(
                    FillUp(
                        timestamp = System.currentTimeMillis(),
                        odometerKm = odometerKm,
                        liters = liters,
                        pricePerLiter = pricePerLiter,
                        totalCost = liters * pricePerLiter,
                        fuelType = fuelType,
                        note = note
                    )
                )
            }
            refresh()
        }
    }

    fun deleteFillUp(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.deleteFillUp(id) }
            refresh()
        }
    }

    fun deleteTrip(id: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.deleteTrip(id) }
            refresh()
        }
    }

    fun setMode(mode: TriggerMode) {
        prefs.mode = mode
        _settingsTick.value = _settingsTick.value + 1
    }

    fun setDevice(address: String, name: String) {
        prefs.deviceAddress = address
        prefs.deviceName = name
        _settingsTick.value = _settingsTick.value + 1
    }

    fun setObdDevice(address: String, name: String) {
        prefs.obdAddress = address
        prefs.obdName = name
        _settingsTick.value = _settingsTick.value + 1
    }

    fun prepareCsvExport(onReady: (List<Uri>) -> Unit) {
        viewModelScope.launch {
            val uris = withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val fillFile = File(dir, "加油记录_$stamp.csv")
                fillFile.writeText(buildString {
                    append("\uFEFF")
                    appendLine("时间,表显里程(km),加油量(L),单价(元/L),总金额(元),油品,单箱油耗(L/100km),备注")
                    val sorted = repo.allFillUps().sortedBy { it.timestamp }
                    sorted.forEachIndexed { i, f ->
                        val prev = if (i > 0) sorted[i - 1] else null
                        val cons = prev?.let {
                            val delta = f.odometerKm - it.odometerKm
                            if (delta > 0) f.liters / delta * 100 else null
                        }
                        appendLine(
                            listOf(
                                fmtTs(f.timestamp), "%.0f".format(f.odometerKm),
                                "%.2f".format(f.liters), "%.2f".format(f.pricePerLiter),
                                "%.2f".format(f.totalCost), f.fuelType,
                                cons?.let { "%.2f".format(it) } ?: "", f.note
                            ).joinToString(",") { csvCell(it) }
                        )
                    }
                })
                val tripFile = File(dir, "行程记录_$stamp.csv")
                tripFile.writeText(buildString {
                    append("\uFEFF")
                    appendLine("开始时间,结束时间,里程(km),均速(km/h),来源,设备")
                    repo.allTrips().sortedBy { it.startTimestamp }.forEach { t ->
                        appendLine(
                            listOf(
                                fmtTs(t.startTimestamp), fmtTs(t.endTimestamp),
                                "%.2f".format(t.distanceKm), "%.1f".format(t.avgSpeedKmh),
                                t.source, t.deviceName
                            ).joinToString(",") { csvCell(it) }
                        )
                    }
                })
                listOf(fillFile, tripFile).map {
                    androidx.core.content.FileProvider.getUriForFile(
                        ctx, "${ctx.packageName}.fileprovider", it
                    )
                }
            }
            onReady(uris)
        }
    }

    private fun fmtTs(ts: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

    private fun csvCell(s: String): String {
        val q = s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (q) "\"${s.replace("\"", "\"\"")}\"" else s
    }
}
