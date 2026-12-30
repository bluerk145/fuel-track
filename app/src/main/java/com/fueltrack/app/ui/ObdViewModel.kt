package com.fueltrack.app.ui

import android.app.Application
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fueltrack.app.bt.AdapterInfo
import com.fueltrack.app.bt.BatteryState
import com.fueltrack.app.bt.DemoObdLink
import com.fueltrack.app.bt.ObdLease
import com.fueltrack.app.bt.DiagCheck
import com.fueltrack.app.bt.DtcCode
import com.fueltrack.app.bt.DtcKind
import com.fueltrack.app.bt.FreezeFrame
import com.fueltrack.app.bt.ObdChannel
import com.fueltrack.app.bt.ObdLink
import com.fueltrack.app.bt.Pids
import com.fueltrack.app.bt.ReadinessStatus
import com.fueltrack.app.bt.VehicleInfo
import com.fueltrack.app.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ObdConnState { DISCONNECTED, CONNECTING, CONNECTED }

data class RecordRow(val ts: Long, val values: Map<Int, Double>)

private data class DiagSnapshot(
    val adapter: AdapterInfo,
    val supported: Set<Int>,
    val readiness: ReadinessStatus?,
    val stored: List<DtcCode>,
    val pending: List<DtcCode>,
    val permanent: List<DtcCode>,
    val vehicle: VehicleInfo,
    val freeze: FreezeFrame,
    val voltage: Double?
)

/**
 * v1.4 / v1.5 OBD 诊断与实时数据的共享 ViewModel。
 * 诊断连接与“蓝牙自动记录”的触发方式无关，可独立连接。
 */
class ObdViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx: Application = app
    private val prefs = Prefs(app)

    private val _demo = MutableStateFlow(prefs.demoMode)
    val demo: StateFlow<Boolean> = _demo

    private val _conn = MutableStateFlow(ObdConnState.DISCONNECTED)
    val conn: StateFlow<ObdConnState> = _conn

    private val _status = MutableStateFlow("未连接 OBD")
    val status: StateFlow<String> = _status

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _adapterInfo = MutableStateFlow(AdapterInfo())
    val adapterInfo: StateFlow<AdapterInfo> = _adapterInfo

    private val _supported = MutableStateFlow<Set<Int>>(emptySet())
    val supported: StateFlow<Set<Int>> = _supported

    private val _stored = MutableStateFlow<List<DtcCode>>(emptyList())
    val stored: StateFlow<List<DtcCode>> = _stored

    private val _pending = MutableStateFlow<List<DtcCode>>(emptyList())
    val pending: StateFlow<List<DtcCode>> = _pending

    private val _permanent = MutableStateFlow<List<DtcCode>>(emptyList())
    val permanent: StateFlow<List<DtcCode>> = _permanent

    private val _readiness = MutableStateFlow<ReadinessStatus?>(null)
    val readiness: StateFlow<ReadinessStatus?> = _readiness

    private val _vehicle = MutableStateFlow<VehicleInfo?>(null)
    val vehicle: StateFlow<VehicleInfo?> = _vehicle

    private val _freeze = MutableStateFlow<FreezeFrame?>(null)
    val freeze: StateFlow<FreezeFrame?> = _freeze

    private val _battery = MutableStateFlow(BatteryState())
    val battery: StateFlow<BatteryState> = _battery

    private val _checks = MutableStateFlow<List<DiagCheck>>(emptyList())
    val checks: StateFlow<List<DiagCheck>> = _checks

    private val _responseNote = MutableStateFlow<String?>(null)
    val responseNote: StateFlow<String?> = _responseNote

    private val _diagRunning = MutableStateFlow(false)
    val diagRunning: StateFlow<Boolean> = _diagRunning

    private val _selected = MutableStateFlow(loadSelectedPids())
    val selected: StateFlow<Set<Int>> = _selected

    private val _live = MutableStateFlow<Map<Int, Double>>(emptyMap())
    val live: StateFlow<Map<Int, Double>> = _live
    private val _rawNotes = MutableStateFlow<Map<Int, String>>(emptyMap())
    /** v2.7：每个 PID 最近一次的原始响应，用来解释「这项为什么没显示」。 */
    val rawNotes: StateFlow<Map<Int, String>> = _rawNotes


    private val _trends = MutableStateFlow<Map<Int, List<Double>>>(emptyMap())
    val trends: StateFlow<Map<Int, List<Double>>> = _trends

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording

    private val _recordCount = MutableStateFlow(0)
    val recordCount: StateFlow<Int> = _recordCount

    private var channel: ObdChannel? = null
    private var pollJob: Job? = null
    private val ioMutex = Mutex()
    private val recordRows = mutableListOf<RecordRow>()

    private fun loadSelectedPids(): Set<Int> {
        val raw = prefs.obdSelectedPids
        val parsed = raw.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
        return if (parsed.isEmpty()) Pids.DEFAULT_SELECTED else parsed
    }

    fun setDemo(enabled: Boolean) {
        prefs.demoMode = enabled
        _demo.value = enabled
        _error.value = null
        if (_conn.value != ObdConnState.DISCONNECTED) disconnect()
    }

    fun connect() {
        if (_conn.value != ObdConnState.DISCONNECTED) return
        _error.value = null
        _conn.value = ObdConnState.CONNECTING
        _status.value = "正在连接…"
        _battery.value = BatteryState()
        recordRows.clear()
        _recordCount.value = 0
        _recording.value = false
        viewModelScope.launch {
            val demoOn = _demo.value
            val addr = prefs.obdAddress
            if (!demoOn && addr.isBlank()) {
                _conn.value = ObdConnState.DISCONNECTED
                _status.value = "未连接 OBD"
                _error.value = "请先在设置中选择 OBD 适配器，或开启演示模式"
                return@launch
            }
            // v2.6：先抢适配器占用权；行程记录服务正在用时不要互相踢下线。
            if (!demoOn && !ObdLease.acquire("diag")) {
                _conn.value = ObdConnState.DISCONNECTED
                _status.value = "未连接 OBD"
                _error.value = "行程记录服务正在使用适配器，请先停止记录再连接诊断"
                return@launch
            }
            val ch: ObdChannel = if (demoOn) DemoObdLink() else ObdLink(ctx, addr)
            // v2.6：不用 withTimeoutOrNull 包住 open()。open() 里头是阻塞式
            // socket/GATT 读写，协程超时也停不掉那条线程，随后 close() 会在 IO
            // 线程还在跑时把链路拆掉 → 系统日志里就是 CONNECTED 27ms 后
            // DISCONNECTED(reason=22 本地挂断) 反复循环。现在每一步都有自己的超时。
            val opened = withContext(Dispatchers.IO) {
                ioMutex.withLock { ch.open() }
            }
            if (!opened) {
                withContext(Dispatchers.IO) { try { ch.close() } catch (e: Exception) { } }
                _conn.value = ObdConnState.DISCONNECTED
                _status.value = "未连接 OBD"
                val why = (ch as? ObdLink)?.lastResponseNote?.takeIf { it.isNotBlank() }
                _error.value = if (why != null) "OBD 连接失败：$why"
                else "OBD 连接失败，请检查适配器是否上电并已配对"
                return@launch
            }
            channel = ch
            _conn.value = ObdConnState.CONNECTED
            _status.value = if (demoOn) {
                "演示模式已连接"
            } else {
                "已连接 ${prefs.obdName.ifBlank { addr }}"
            }
            runDiagnosticsInternal()
            startPolling()
        }
    }

    fun disconnect() {
        pollJob?.cancel()
        pollJob = null
        val ch = channel
        channel = null
        _recording.value = false
        _conn.value = ObdConnState.DISCONNECTED
        _status.value = "未连接 OBD"
        _live.value = emptyMap()
        _responseNote.value = null
        if (ch != null) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    try {
                        ioMutex.withLock { ch.close() }
                    } catch (e: Exception) {
                    }
                }
                ObdLease.release("diag")
            }
        } else {
            ObdLease.release("diag")
        }
    }
    fun runDiagnostics() {
        if (channel == null) {
            _error.value = "请先连接 OBD"
            return
        }
        viewModelScope.launch { runDiagnosticsInternal() }
    }

    fun clearDtc() {
        val ch = channel ?: return
        viewModelScope.launch {
            _diagRunning.value = true
            _error.value = null
            try {
                val ok = withContext(Dispatchers.IO) {
                    ioMutex.withLock { ch.clearDtc() }
                }
                if (ok) {
                    runDiagnosticsInternal()
                } else {
                    _error.value = "清除故障码失败"
                }
            } catch (e: Exception) {
                _error.value = "清除故障码失败：${e.message ?: "未知错误"}"
            } finally {
                _diagRunning.value = false
            }
        }
    }

    private suspend fun runDiagnosticsInternal() {
        val ch = channel ?: return
        _diagRunning.value = true
        _error.value = null
        try {
            ch.clearNotes()
            val snap = withContext(Dispatchers.IO) {
                ioMutex.withLock {
                    DiagSnapshot(
                        adapter = ch.adapterInfo(),
                        supported = ch.supportedPids(),
                        readiness = ch.readiness(),
                        stored = ch.readDtc(DtcKind.STORED),
                        pending = ch.readDtc(DtcKind.PENDING),
                        permanent = ch.readDtc(DtcKind.PERMANENT),
                        vehicle = ch.vehicleInfo(),
                        freeze = ch.freezeFrame(),
                        voltage = ch.readVoltage()
                    )
                }
            }
            _adapterInfo.value = snap.adapter
            _supported.value = snap.supported
            _readiness.value = snap.readiness
            _stored.value = snap.stored
            _pending.value = snap.pending
            _permanent.value = snap.permanent
            _vehicle.value = snap.vehicle
            _freeze.value = snap.freeze
            snap.voltage?.let { volt ->
                val b = _battery.value
                _battery.value = BatteryState(
                    current = volt,
                    min = minOf(b.min ?: volt, volt),
                    max = maxOf(b.max ?: volt, volt)
                )
            }
            _responseNote.value = ch.lastResponseNote
            _checks.value = buildChecks(snap)
            _status.value = if (_demo.value) "演示模式 · 检测完成" else "检测完成"
        } catch (e: Exception) {
            _error.value = "诊断失败：${e.message ?: "未知错误"}"
        } finally {
            _diagRunning.value = false
        }
    }

    private fun buildChecks(s: DiagSnapshot): List<DiagCheck> {
        val out = mutableListOf<DiagCheck>()
        out += DiagCheck(
            label = "电瓶电压",
            value = s.voltage?.let { "%.2f V".format(it) } ?: "未读取",
            ok = s.voltage != null && s.voltage >= 12.0
        )
        val rd = s.readiness
        out += DiagCheck(
            label = "故障灯 (MIL)",
            value = when {
                rd == null -> "不支持"
                rd.milOn -> "点亮"
                else -> "熄灭"
            },
            ok = rd != null && !rd.milOn
        )
        out += DiagCheck("存储故障码", "${s.stored.size} 个", s.stored.isEmpty())
        out += DiagCheck("待定故障码", "${s.pending.size} 个", s.pending.isEmpty())
        out += DiagCheck("永久故障码", "${s.permanent.size} 个", s.permanent.isEmpty())
        val supportedItems = rd?.items?.filter { it.supported } ?: emptyList()
        val done = supportedItems.count { it.complete }
        out += DiagCheck(
            label = "就绪状态",
            value = if (rd == null) "不支持" else "$done/${supportedItems.size} 完成",
            ok = rd != null && supportedItems.isNotEmpty() && done == supportedItems.size
        )
        out += DiagCheck(
            label = "VIN",
            value = s.vehicle.vin ?: "未读取",
            ok = !s.vehicle.vin.isNullOrBlank()
        )
        out += DiagCheck(
            label = "支持的 PID",
            value = "${s.supported.size} 个",
            ok = s.supported.isNotEmpty()
        )
        return out
    }

    fun togglePid(pid: Int) {
        val next = _selected.value.toMutableSet()
        if (next.contains(pid)) {
            if (next.size <= 1) return
            next.remove(pid)
        } else {
            next.add(pid)
        }
        _selected.value = next
        prefs.obdSelectedPids = next.joinToString(",")
    }

    fun setRecording(on: Boolean) {
        if (on && !_recording.value) {
            recordRows.clear()
            _recordCount.value = 0
        }
        _recording.value = on
    }

    fun clearRecords() {
        recordRows.clear()
        _recordCount.value = 0
    }

    /**
     * v2.4：链路已经断了（适配器断电、蓝牙关闭、走出范围）。
     * 明确切回「未连接」并说明原因，而不是停在「已连接/连接中」。
     */
    private suspend fun handleLinkLost(ch: ObdChannel) {
        pollJob?.cancel()
        pollJob = null
        if (channel === ch) channel = null
        _recording.value = false
        _conn.value = ObdConnState.DISCONNECTED
        _status.value = "连接已断开"
        _error.value = "适配器已断开：可能已断电、蓝牙关闭或超出范围，请检查后重新连接"
        _live.value = emptyMap()
        withContext(Dispatchers.IO) {
            try {
                ioMutex.withLock { ch.close() }
            } catch (e: Exception) {
            }
        }
        ObdLease.release("diag")
    }

    private fun startPolling() {
        var emptyCycles = 0
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                val ch = channel ?: break
                // v2.4：先轻量确认链路还在（BLE 断开回调是即时的），避免断电后还显示已连接。
                val alive = try {
                    withContext(Dispatchers.IO) { ioMutex.withLock { ch.isOpen() } }
                } catch (e: Exception) {
                    false
                }
                if (!alive) {
                    handleLinkLost(ch)
                    break
                }
                val pids = _selected.value.toList()
                val result: Triple<Map<Int, Double>, Map<Int, String>, Double?>? = try {
                    withContext(Dispatchers.IO) {
                        ioMutex.withLock {
                            val values = LinkedHashMap<Int, Double>()
                            for (pid in pids) {
                                ch.readPid(pid)?.let { values[pid] = it }
                            }
                            // v2.7：把每个 PID 的原始响应带出来，界面才能解释「为什么这项是空的」。
                            val raws = LinkedHashMap<Int, String>()
                            pids.forEach { p -> ch.rawFor(p)?.let { raws[p] = it } }
                            // 0x42 已勾选时就不再重复读一次，省一个命令的往返。
                            val volt = values[0x42] ?: ch.readVoltage()
                            Triple(values, raws, volt)
                        }
                    }
                } catch (e: Exception) {
                    null
                }
                if (result == null) {
                    // v2.4：链路已断（适配器断电/离开范围）就立刻报断开，别一直显示「已连接」。
                    val alive = try {
                        withContext(Dispatchers.IO) { ioMutex.withLock { ch.isOpen() } }
                    } catch (e: Exception) {
                        false
                    }
                    if (!alive) {
                        handleLinkLost(ch)
                        break
                    }
                    delay(600)
                    continue
                }
                val values = result.first
                val raws = result.second
                val voltage = result.third
                // v2.7：把原始响应交给界面（空响应也能看出是超时 / NO DATA / 7F）。
                _rawNotes.value = raws
                // v2.5：整轮都没读到数据时给出提示（而不是静默），但不轻易断开连接。
                if (values.isEmpty()) {
                    emptyCycles++
                    if (emptyCycles >= 2) {
                        _error.value = "车辆数据无响应：适配器在线，但 ECU 没回数据。（" +
                            "检查点火开关、OBD 插头；部分车型需开启发动机）"
                    }
                } else {
                    if (emptyCycles > 0) _error.value = null
                    emptyCycles = 0
                }
                // 合并而不是整体替换：偶发读失败的项保留上一轮的值，避免仪表闪一下。
                val merged = _live.value.toMutableMap()
                merged.putAll(values)
                _live.value = merged
                if (values.isNotEmpty()) {
                    val next = _trends.value.toMutableMap()
                    values.forEach { (pid, value) ->
                        val series = (next[pid] ?: emptyList()) + value
                        next[pid] = if (series.size > 60) series.takeLast(60) else series
                    }
                    _trends.value = next
                }
                if (voltage != null) {
                    val b = _battery.value
                    _battery.value = BatteryState(
                        current = voltage,
                        min = minOf(b.min ?: voltage, voltage),
                        max = maxOf(b.max ?: voltage, voltage)
                    )
                }
                if (_recording.value) {
                    recordRows.add(RecordRow(System.currentTimeMillis(), values))
                    _recordCount.value = recordRows.size
                }
                delay(600)
            }
        }
    }

    fun exportLiveCsv(onReady: (Uri) -> Unit) {
        val rows = recordRows.toList()
        val pids = if (rows.isEmpty()) {
            Pids.ALL.filter { _selected.value.contains(it.pid) }
        } else {
            val keys = rows.flatMap { it.values.keys }.toSet()
            Pids.ALL.filter { keys.contains(it.pid) }
        }
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val file = File(dir, "OBD实时数据_$stamp.csv")
                file.writeText(buildString {
                    append('\uFEFF')
                    append("时间")
                    pids.forEach {
                        append(",")
                        append(it.label)
                        append("(")
                        append(it.unit)
                        append(")")
                    }
                    append("\r\n")
                    rows.forEach { row ->
                        append(fmtTs(row.ts))
                        pids.forEach { spec ->
                            append(",")
                            row.values[spec.pid]?.let { append("%.${spec.decimals}f".format(it)) }
                        }
                        append("\r\n")
                    }
                })
                FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            }
            onReady(uri)
        }
    }

    private fun fmtTs(ts: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ts))

    override fun onCleared() {
        pollJob?.cancel()
        pollJob = null
        val ch = channel
        channel = null
        try {
            ch?.close()
        } catch (e: Exception) {
        }
        super.onCleared()
    }
}
