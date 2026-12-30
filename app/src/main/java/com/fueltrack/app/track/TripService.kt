package com.fueltrack.app.track

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.fueltrack.app.MainActivity
import com.fueltrack.app.R
import com.fueltrack.app.bt.BluetoothMonitor
import com.fueltrack.app.bt.BtGate
import com.fueltrack.app.bt.Elm327Client
import com.fueltrack.app.bt.ObdLease
import com.fueltrack.app.bt.ObdData
import com.fueltrack.app.bt.RootHelper
import com.fueltrack.app.data.LiveTrip
import com.fueltrack.app.data.FuelSource
import com.fueltrack.app.data.FillSource
import com.fueltrack.app.data.FillUp
import com.fueltrack.app.data.Prefs
import com.fueltrack.app.data.Repository
import com.fueltrack.app.data.TrackerStatus
import com.fueltrack.app.data.Trip
import com.fueltrack.app.data.TriggerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class TripService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private var gps: GpsTracker? = null
    private var elm: Elm327Client? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var running = false
    private var startTs = 0L
    private var distanceKm = 0.0
    private var avgSpeed = 0.0
    private var maxSpeed = 0.0
    private var manual = false
    private var lastSource = ""
    private var tripDeviceAddress = ""
    private var tripDeviceName = ""
    private val fuelSamples = mutableListOf<Double>()
    // v1.8：OBD 分段油耗累计
    private var fuelAcc: FuelAccumulator? = null
    private var lastObdSampleTs = 0L
    private var obdFuelSource = FuelSource.NONE

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        repo = Repository(this)
        createChannel()
        TrackerState.status.value = TrackerStatus.WAITING
        startForeground(NOTIF_ID, buildNotification("等待蓝牙连接"))
        BluetoothMonitor.registerProfileProxies(this)
        BluetoothMonitor.startAclWatch(this)
        scope.launch { monitorLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // v1.9：门控生效时，没连上指定蓝牙就不在后台常驻（不刷通知、不占定位）。
        if (intent?.action == null && !manual && !BtGate.backgroundAllowed(this, prefs)) {
            TrackerState.status.value = TrackerStatus.WAITING
            TrackerState.lastError.value = "等待指定蓝牙连接后才在后台运行"
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                manual = false
                stopTracking()
                stopObd()
                stopSelf()
            }
            ACTION_RECORD_ONCE -> {
                if (!running) {
                    manual = true
                    stopObd()
                    beginTracking("手动", "", "手动")
                    notify("手动记录进行中")
                }
            }
            ACTION_STOP_RECORD -> {
                manual = false
                stopTracking()
            }
            ACTION_BLUETOOTH_CONNECTED -> onBluetoothConnected()
            ACTION_BLUETOOTH_DISCONNECTED, ACTION_BLUETOOTH_OFF -> onBluetoothDisconnected()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopTracking()
        stopObd()
        releaseWakeLock()
        BluetoothMonitor.stopAclWatch(this)
        BluetoothMonitor.stopProfileProxies(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        scope.cancel()
        super.onDestroy()
    }

    private fun onBluetoothConnected() {
        if (manual) return
        when (prefs.mode) {
            TriggerMode.HANDSFREE -> {
                val addr = prefs.deviceAddress
                if (addr.isNotBlank()) beginTracking(TriggerMode.HANDSFREE.name, addr, prefs.deviceName.ifBlank { addr })
            }
            TriggerMode.OBD -> startObd()
        }
    }

    private fun onBluetoothDisconnected() {
        if (manual) return
        stopTracking()
        stopObd()
        stopSelf()
    }

    private suspend fun monitorLoop() {
        while (scope.isActive) {
            try {
                if (!manual) {
                    // v1.9：指定蓝牙断开后不再后台常驻，等下一次连接广播重新拉起。
                    if (!BtGate.backgroundAllowed(this, prefs)) {
                        stopTracking()
                        stopObd()
                        stopSelf()
                        return
                    }
                    val mode = prefs.mode
                    val selected = selectedAddress(mode)
                    if (running && (lastSource != mode.name || tripDeviceAddress != selected)) {
                        stopTracking()
                        stopObd()
                    }
                    if (elm != null && (mode != TriggerMode.OBD || selected != prefs.obdAddress)) stopObd()

                    when (mode) {
                        TriggerMode.HANDSFREE -> {
                            val connected = selected.isNotBlank() && BluetoothMonitor.isAudioConnected(this, selected)
                            if (running && !connected) stopTracking()
                            if (!running && connected) {
                                beginTracking(mode.name, selected, prefs.deviceName.ifBlank { selected })
                            }
                        }
                        TriggerMode.OBD -> {
                            val connected = selected.isNotBlank() && BluetoothMonitor.isAclConnected(this, selected)
                            if (!connected) {
                                if (running && lastSource == TriggerMode.OBD.name) stopTracking()
                                stopObd()
                            } else if (!running && elm == null) {
                                startObd()
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                TrackerState.lastError.value = e.message
            }
            delay(3000)
        }
    }

    private fun selectedAddress(mode: TriggerMode): String =
        if (mode == TriggerMode.OBD) prefs.obdAddress else prefs.deviceAddress

    private fun startObd() {
        if (manual || running || elm != null) return
        val addr = prefs.obdAddress
        if (addr.isBlank()) return
        // v2.6：诊断页正在用适配器时，行程记录不再抢连，避免互相踢下线。
        if (!ObdLease.acquire("trip")) {
            TrackerState.status.value = TrackerStatus.WAITING
            TrackerState.live.value = LiveTrip(
                source = TriggerMode.OBD.name,
                deviceName = prefs.obdName.ifBlank { addr },
                note = "诊断页正在使用适配器，记录服务稍后自动接管"
            )
            return
        }
        val name = prefs.obdName.ifBlank { addr }
        TrackerState.status.value = TrackerStatus.WAITING
        TrackerState.live.value = LiveTrip(source = TriggerMode.OBD.name, deviceName = name, note = "正在连接 OBD…")
        notify("正在连接 OBD · $name")
        lateinit var client: Elm327Client
        client = Elm327Client(this, addr) { data ->
            scope.launch { if (elm === client) onObd(data) }
        }
        elm = client
        client.start(scope)
    }

    private fun stopObd() {
        val client = elm
        elm = null
        client?.stop()
        ObdLease.release("trip")
    }

    private fun beginTracking(source: String, address: String, deviceName: String) {
        if (running) return
        running = true
        startTs = System.currentTimeMillis()
        distanceKm = 0.0
        avgSpeed = 0.0
        maxSpeed = 0.0
        lastSource = source
        tripDeviceAddress = address
        tripDeviceName = deviceName
        fuelSamples.clear()
        acquireWakeLock()
        TrackerState.status.value = TrackerStatus.RUNNING
        TrackerState.live.value = LiveTrip(
            running = true,
            startTimestamp = startTs,
            source = source,
            deviceName = deviceName
        )

        val g = GpsTracker(this, prefs.minIntervalSec, prefs.minAccuracyMeters, prefs.minMoveMeters.toDouble())
        gps = g
        val ok = g.start { dist, spd, avg ->
            if (!running) return@start
            distanceKm = dist
            avgSpeed = avg
            if (spd > maxSpeed) maxSpeed = spd
            val estimate = fuelEstimate(dist)
            val live = TrackerState.live.value
            TrackerState.live.value = live.copy(
                running = true,
                startTimestamp = startTs,
                distanceKm = dist,
                currentSpeedKmh = spd,
                avgSpeedKmh = avg,
                maxSpeedKmh = maxOf(spd, live.maxSpeedKmh),
                source = source,
                deviceName = deviceName,
                startFuelLevelPct = estimate?.startPct,
                endFuelLevelPct = estimate?.endPct,
                estimatedFuelLiters = estimate?.liters,
                estimatedLPer100Km = estimate?.lPer100Km
            )
        }
        if (!ok) {
            TrackerState.lastError.value = "GPS 不可用，请检查定位权限和后台定位设置"
            stopTracking()
            stopSelf()
            return
        }
        notify("正在记录 · $deviceName")
    }

    private fun onObd(data: ObdData) {
        if (!data.connected) {
            if (!manual && running && lastSource == TriggerMode.OBD.name) {
                stopTracking()
            } else if (!running) {
                TrackerState.status.value = TrackerStatus.WAITING
                TrackerState.live.value = LiveTrip(
                    source = TriggerMode.OBD.name,
                    deviceName = prefs.obdName.ifBlank { prefs.obdAddress },
                    note = data.err.ifBlank { "等待 OBD 连接" }
                )
            }
            return
        }

        if (!running && !manual) {
            val addr = prefs.obdAddress
            beginTracking(TriggerMode.OBD.name, addr, prefs.obdName.ifBlank { addr })
        }
        if (!running || lastSource != TriggerMode.OBD.name) return

        // v1.8：按车速分档累计油耗，优先 5E 燃油率，其次 10 空气流量。
        accumulateBandFuel(data)

        data.fuelLevelPct?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { fuelSamples += it }
        val estimate = fuelEstimate(distanceKm)
        val live = TrackerState.live.value
        TrackerState.live.value = live.copy(
            rpm = data.rpm ?: live.rpm,
            fuelLevelPct = data.fuelLevelPct ?: live.fuelLevelPct,
            startFuelLevelPct = estimate?.startPct,
            endFuelLevelPct = estimate?.endPct,
            estimatedFuelLiters = estimate?.liters,
            estimatedLPer100Km = estimate?.lPer100Km,
            currentSpeedKmh = data.speedKmh?.toDouble() ?: live.currentSpeedKmh,
            fuelRateLph = data.fuelRateLph
                ?: data.mafGps?.let { FuelFormulas.litersPerHourFromMaf(it) },
            fuelSource = obdFuelSource,
            note = data.err.ifBlank { data.note }
        )
    }

    /** 车速来自 OBD（PID 0D），每两次采样间隔作为积分步长。 */
    private fun accumulateBandFuel(data: ObdData) {
        val speed = data.speedKmh ?: return
        val now = System.currentTimeMillis()
        val dt = if (lastObdSampleTs == 0L) 0.0 else (now - lastObdSampleTs) / 1000.0
        lastObdSampleTs = now
        if (dt < 0.2 || dt > 15.0) return

        val acc = fuelAcc ?: FuelAccumulator().also { fuelAcc = it }
        val rate = data.fuelRateLph?.takeIf { it.isFinite() && it > 0.0 }
        val mafRate = data.mafGps?.let { FuelFormulas.litersPerHourFromMaf(it) }
        val source = when {
            rate != null -> FuelSource.FUEL_RATE
            mafRate != null && mafRate > 0.0 -> FuelSource.MAF
            else -> FuelSource.NONE
        }
        acc.add(speed.toDouble(), dt, rate ?: mafRate, source)
        obdFuelSource = acc.source
        TrackerState.bands.value = acc.snapshot()
        TrackerState.fuelSource.value = acc.source
    }

    private fun fuelEstimate(distance: Double): FuelEstimate? {
        if (fuelSamples.size < 6) return null
        val startPct = median(fuelSamples.take(3))
        val endPct = median(fuelSamples.takeLast(3))
        val liters = (startPct - endPct) / 100.0 * prefs.tankCapacityLiters
        return FuelEstimate(
            startPct = startPct,
            endPct = endPct,
            liters = liters.takeIf { it > 0.0 && it.isFinite() },
            lPer100Km = liters.takeIf { it > 0.0 && it.isFinite() && distance > 0.03 }
                ?.let { it / distance * 100.0 }
        )
    }

    private fun median(values: List<Double>): Double = values.sorted()[values.size / 2]

    private fun stopTracking() {
        if (!running) return
        running = false
        val endTs = System.currentTimeMillis()
        val routePoints = gps?.routePoints()?.toList() ?: emptyList()
        gps?.stop()
        gps = null
        if (lastSource == TriggerMode.OBD.name) stopObd()
        releaseWakeLock()
        val dist = distanceKm
        val estimate = fuelEstimate(dist)
        val dur = (endTs - startTs) / 3600000.0
        val avg = if (dur > 0) dist / dur else avgSpeed
        if (dist > 0.03) {
            try {
                repo.addTrip(
                    Trip(
                        startTimestamp = startTs,
                        endTimestamp = endTs,
                        distanceKm = dist,
                        avgSpeedKmh = if (avg.isFinite()) avg else 0.0,
                        source = lastSource,
                        deviceName = tripDeviceName,
                        startFuelLevelPct = estimate?.startPct,
                        endFuelLevelPct = estimate?.endPct,
                        estimatedFuelLiters = estimate?.liters,
                        estimatedLPer100Km = estimate?.lPer100Km,
                        route = routePoints
                    )
                )
            } catch (e: Exception) {
                TrackerState.lastError.value = "行程保存失败：${e.message}"
            }
        }
        fuelSamples.clear()
        flushBandFuel()
        // v2.0：OBD 模式下油位明显上升，视为途中加油，写一条 OBD 油位记录（单价/升数可后补）
        recordObdRefuel(estimate, endTs)
        TrackerState.status.value = TrackerStatus.STOPPED
        TrackerState.live.value = LiveTrip()
        notify("已结束 · 等待蓝牙连接")
    }

    /** 行程结束时油位涨了 ≥3% 就记一笔加油；记录来源标记为 OBD，单价留空待用户补填。 */
    private fun recordObdRefuel(estimate: FuelEstimate?, endTs: Long) {
        if (lastSource != TriggerMode.OBD.name) return
        val start = estimate?.startPct ?: return
        val end = estimate?.endPct ?: return
        if (!FuelFormulas.detectsRefuel(start, end)) return
        val liters = FuelFormulas.litersFromLevelDelta(start, end, prefs.tankCapacityLiters)
        if (liters <= 0.0 || !liters.isFinite()) return
        try {
            repo.addFillUp(
                FillUp(
                    timestamp = endTs,
                    odometerKm = 0.0,
                    liters = liters,
                    pricePerLiter = 0.0,
                    totalCost = 0.0,
                    fuelType = "未填",
                    note = "OBD 自动识别：油位 %.1f%% → %.1f%%（升数按油箱 %.0fL 估算）"
                        .format(start, end, prefs.tankCapacityLiters),
                    source = FillSource.OBD,
                    levelPct = end
                )
            )
        } catch (e: Exception) {
            TrackerState.lastError.value = "OBD 加油记录保存失败：${e.message}"
        }
    }

    /** 行程结束把分档油耗累计进数据库，供「分段油耗」长期分析。 */
    private fun flushBandFuel() {
        val acc = fuelAcc ?: return
        fuelAcc = null
        lastObdSampleTs = 0L
        val snap = acc.snapshot()
        if (snap.any { it.distanceKm > 0.0 || it.liters > 0.0 }) {
            try {
                repo.addBandStats(snap)
            } catch (e: Exception) {
                TrackerState.lastError.value = "分段油耗保存失败：${e.message}"
            }
        }
        TrackerState.bands.value = emptyList()
        TrackerState.fuelSource.value = FuelSource.NONE
        obdFuelSource = FuelSource.NONE
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fueltrack:trip").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (e: Exception) { }
        wakeLock = null
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "行程监控", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(text: String): android.app.Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TripService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("油耗记")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(R.drawable.ic_notification, "停止", stop)
            .build()
    }

    private fun notify(text: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(text))
        } catch (e: Exception) {
        }
    }

    companion object {
        const val CHANNEL_ID = "fueltrack"
        const val NOTIF_ID = 8081
        const val ACTION_STOP = "com.fueltrack.app.STOP"
        const val ACTION_RECORD_ONCE = "com.fueltrack.app.RECORD_ONCE"
        const val ACTION_STOP_RECORD = "com.fueltrack.app.STOP_RECORD"
        const val ACTION_BLUETOOTH_CONNECTED = "com.fueltrack.app.BLUETOOTH_CONNECTED"
        const val ACTION_BLUETOOTH_DISCONNECTED = "com.fueltrack.app.BLUETOOTH_DISCONNECTED"
        const val ACTION_BLUETOOTH_OFF = "com.fueltrack.app.BLUETOOTH_OFF"

        fun start(ctx: Context, action: String? = null) {
            dispatch(ctx, action, true)
        }

        fun stop(ctx: Context) {
            dispatch(ctx, ACTION_STOP, false)
        }

        fun recordOnce(ctx: Context) {
            dispatch(ctx, ACTION_RECORD_ONCE, false)
        }

        fun stopRecord(ctx: Context) {
            dispatch(ctx, ACTION_STOP_RECORD, false)
        }

        private fun dispatch(ctx: Context, action: String?, foreground: Boolean) {
            val intent = Intent(ctx, TripService::class.java).setAction(action)
            val rootAssist = Prefs(ctx).rootAssist
            // 开了 Root 辅助时优先走 root 静默通道：不受后台启动限制，也不会把界面顶到前台。
            if (rootAssist && RootHelper.startService(ctx, action, foreground)) return
            try {
                if (foreground) ctx.startForegroundService(intent) else ctx.startService(intent)
            } catch (e: Exception) {
                if (!rootAssist && RootHelper.startService(ctx, action, foreground)) return
                TrackerState.lastError.value = "后台服务启动失败：${e.message ?: "请检查权限或启用 Root 辅助"}"
            }
        }
    }
}
private data class FuelEstimate(
    val startPct: Double,
    val endPct: Double,
    val liters: Double?,
    val lPer100Km: Double?
)
