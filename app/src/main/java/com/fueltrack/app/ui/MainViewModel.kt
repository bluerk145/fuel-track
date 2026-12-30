package com.fueltrack.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fueltrack.app.bt.RootHelper
import com.fueltrack.app.bt.BleScan
import com.fueltrack.app.data.FillUp
import com.fueltrack.app.data.BandStat
import com.fueltrack.app.data.Prefs
import com.fueltrack.app.data.Repository
import com.fueltrack.app.data.Stats
import com.fueltrack.app.data.Trip
import com.fueltrack.app.data.RouteCodec
import com.fueltrack.app.data.TriggerMode
import com.fueltrack.app.util.AuditReport
import com.fueltrack.app.util.PermissionAudit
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

    private val _bandStats = MutableStateFlow<List<BandStat>>(emptyList())
    val bandStats: StateFlow<List<BandStat>> = _bandStats

    private val _settingsTick = MutableStateFlow(0)
    val settingsTick: StateFlow<Int> = _settingsTick

    private val _rootBusy = MutableStateFlow(false)
    val rootBusy: StateFlow<Boolean> = _rootBusy

    private val _rootStatus = MutableStateFlow(
        if (prefs.rootAssist) "Root 后台辅助已启用" else "未启用；可继续使用系统权限流程"
    )
    val rootStatus: StateFlow<String> = _rootStatus

    private val _audit = MutableStateFlow(AuditReport())
    val audit: StateFlow<AuditReport> = _audit

    private val _auditBusy = MutableStateFlow(false)
    val auditBusy: StateFlow<Boolean> = _auditBusy

    // ---- v2.3：BLE 适配器扫描（BLE 型 OBD 不参与系统配对，需现扫） ----
    private val _bleDevices = MutableStateFlow<List<BleScan.Item>>(emptyList())
    val bleDevices: StateFlow<List<BleScan.Item>> = _bleDevices

    private val _bleScanBusy = MutableStateFlow(false)
    val bleScanBusy: StateFlow<Boolean> = _bleScanBusy

    fun startBleScan() {
        if (_bleScanBusy.value) return
        _bleScanBusy.value = true
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) { BleScan(ctx).scan(8) }
            _bleDevices.value = found
            _bleScanBusy.value = false
        }
    }

    init {
        refresh()
        runAudit()
    }

    fun refresh() {
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                Triple(repo.allFillUps(), repo.allTrips(), repo.stats())
            }
            _fillUps.value = data.first
            _trips.value = data.second
            _stats.value = data.third
            _bandStats.value = withContext(Dispatchers.IO) { repo.bandStats() }
            _settingsTick.value = _settingsTick.value + 1
        }
    }

    /** 清空分段油耗累计（v1.8）。 */
    fun clearBandStats() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.clearBandStats() }
            refresh()
        }
    }
    /** 行程结束后只刷新分档油耗，不牵动设置页。 */
    fun reloadBands() {
        viewModelScope.launch {
            _bandStats.value = withContext(Dispatchers.IO) { repo.bandStats() }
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

    /** v2.0：补填/修正一条加油记录（OBD 记录的单价、升数都可后补）。 */
    fun updateFillUp(id: Long, odometerKm: Double, liters: Double, price: Double, fuelType: String, note: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.updateFillUp(id, odometerKm, liters, price, fuelType, note) }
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

    fun setTankCapacity(liters: Double) {
        prefs.tankCapacityLiters = liters
        _settingsTick.value = _settingsTick.value + 1
    }

    fun setRootAssist(enabled: Boolean) {
        if (!enabled) {
            prefs.rootAssist = false
            _rootStatus.value = "已停用；后台启动使用系统权限"

            return
        }
        if (_rootBusy.value) return
        _rootBusy.value = true
        _rootStatus.value = "正在请求 Root 授权…"
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { RootHelper.enable(ctx) }
            prefs.rootAssist = result.success
            _rootStatus.value = result.message
            _rootBusy.value = false
            runAudit()
        }
    }

    fun setBootAutoStart(enabled: Boolean) {
        prefs.bootAutoStart = enabled
        _settingsTick.value = _settingsTick.value + 1
    }

    fun setAutoStartOnBtOnly(enabled: Boolean) {
        prefs.autoStartOnBtOnly = enabled
        _settingsTick.value = _settingsTick.value + 1
    }

    /** 手动触发权限自检（设置页「一键自检」/ 进入设置页时自动跑一次）。 */
    fun runAudit() {
        if (_auditBusy.value) return
        _auditBusy.value = true
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) {
                PermissionAudit.run(ctx, RootHelper.isAvailable())
            }
            _audit.value = report
            _auditBusy.value = false
        }
    }

    /** 用 Root 一次性补齐当前缺失的运行时权限，然后重跑自检。 */
    fun grantMissingWithRoot() {
        if (_rootBusy.value) return
        _rootBusy.value = true
        _rootStatus.value = "正在用 Root 补齐权限…"
        viewModelScope.launch {
            val missing = PermissionAudit.missingRuntimePermissions(ctx)
            val result = withContext(Dispatchers.IO) { RootHelper.grantPermissions(ctx, missing) }
            if (result.success) prefs.rootAssist = true
            _rootStatus.value = result.message
            _rootBusy.value = false
            runAudit()
        }
    }

    fun prepareCsvExport(onReady: (List<Uri>) -> Unit) {
        viewModelScope.launch {
            val uris = withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val fillFile = File(dir, "加油记录_$stamp.csv")
                fillFile.writeText(buildString {
                    append("\uFEFF")
                    appendLine("时间,来源,油位(%),表显里程(km),加油量(L),单价(元/L),总金额(元),油品,单箱油耗(L/100km),备注")
                    val sorted = repo.allFillUps().sortedBy { it.timestamp }
                    sorted.forEachIndexed { i, f ->
                        val prev = if (i > 0) sorted[i - 1] else null
                        val cons = prev?.let {
                            val delta = f.odometerKm - it.odometerKm
                            if (delta > 0) f.liters / delta * 100 else null
                        }
                        appendLine(
                            listOf(
                                fmtTs(f.timestamp), f.source.label,
                                f.levelPct?.let { "%.1f".format(it) } ?: "",
                                "%.0f".format(f.odometerKm),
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
                    appendLine("开始时间,结束时间,里程(km),均速(km/h),来源,设备,起始油位(%),结束油位(%),估算耗油(L),估算油耗(L/100km),路线点数,路线距离(km)")
                    repo.allTrips().sortedBy { it.startTimestamp }.forEach { t ->
                        val routeKm = RouteCodec.totalKm(t.route)
                        appendLine(
                            listOf(
                                fmtTs(t.startTimestamp), fmtTs(t.endTimestamp),
                                "%.3f".format(t.distanceKm), "%.1f".format(t.avgSpeedKmh),
                                t.source, t.deviceName,
                                t.startFuelLevelPct?.let { "%.1f".format(it) } ?: "",
                                t.endFuelLevelPct?.let { "%.1f".format(it) } ?: "",
                                t.estimatedFuelLiters?.let { "%.2f".format(it) } ?: "",
                                t.estimatedLPer100Km?.let { "%.2f".format(it) } ?: "",
                                t.route.size.toString(), "%.3f".format(routeKm)
                            ).joinToString(",") { csvCell(it) }
                        )
                    }
                })
                // v2.1：路线点单独导出，一条文件里带行程起点时间，方便在地图上复现
                val routeFile = File(dir, "路线轨迹_$stamp.csv")
                routeFile.writeText(buildString {
                    append("\uFEFF")
                    appendLine("行程开始时间,点序号,纬度,经度")
                    repo.allTrips().sortedBy { it.startTimestamp }.forEach { t ->
                        t.route.forEachIndexed { index, point ->
                            appendLine(
                                listOf(
                                    fmtTs(t.startTimestamp), index.toString(),
                                    "%.6f".format(point.lat), "%.6f".format(point.lng)
                                ).joinToString(",") { csvCell(it) }
                            )
                        }
                    }
                })
                listOf(fillFile, tripFile, routeFile).map {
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
