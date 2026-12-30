package com.fueltrack.app.track

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.fueltrack.app.MainActivity
import com.fueltrack.app.R
import com.fueltrack.app.bt.BluetoothMonitor
import com.fueltrack.app.bt.Elm327Client
import com.fueltrack.app.bt.ObdData
import com.fueltrack.app.data.LiveTrip
import com.fueltrack.app.data.Prefs
import com.fueltrack.app.data.Repository
import com.fueltrack.app.data.TrackerStatus
import com.fueltrack.app.data.Trip
import com.fueltrack.app.data.TriggerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class TripService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var prefs: Prefs
    private lateinit var repo: Repository
    private var gps: GpsTracker? = null
    private var elm: Elm327Client? = null
    private var running = false
    private var startTs = 0L
    private var distanceKm = 0.0
    private var avgSpeed = 0.0
    private var maxSpeed = 0.0
    private var lastSpeed = 0.0
    private var manual = false
    private var lastSource = ""

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        repo = Repository(this)
        createChannel()
        startForeground(NOTIF_ID, buildNotification("等待蓝牙连接"))
        BluetoothMonitor.registerProfileProxies(this)
        BluetoothMonitor.startAclWatch(this)
        scope.launch { monitorLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTracking()
                stopSelf()
            }
            ACTION_RECORD_ONCE -> {
                manual = true
                lastSource = "手动"
                beginTracking(prefs.mode.name, prefs.deviceName.ifBlank { "手动" })
                notify("手动记录进行中")
            }
            ACTION_STOP_RECORD -> {
                manual = false
                stopTracking()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopTracking()
        BluetoothMonitor.stopAclWatch(this)
        scope.cancel()
        super.onDestroy()
    }


    private suspend fun monitorLoop() {
        while (scope.isActive) {
            try {
                val mode = prefs.mode
                if (running) {
                    if (manual) {
                        // 手动模式不自动结束
                    } else if (mode == TriggerMode.HANDSFREE) {
                        val addr = prefs.deviceAddress
                        if (addr.isNotBlank() && !BluetoothMonitor.isAudioConnected(this, addr)) {
                            stopTracking()
                        }
                    } else {
                        if (elm == null) stopTracking()
                    }
                } else {
                    if (manual) {
                        // 等待手动开始
                    } else if (mode == TriggerMode.HANDSFREE) {
                        val addr = prefs.deviceAddress
                        if (addr.isNotBlank() && BluetoothMonitor.isAudioConnected(this, addr)) {
                            lastSource = "免提"
                            beginTracking(mode.name, prefs.deviceName.ifBlank { addr })
                        }
                    } else {
                        val addr = prefs.obdAddress.ifBlank { prefs.deviceAddress }
                        if (addr.isNotBlank() && BluetoothMonitor.isEnabled(this)) {
                            lastSource = "OBD"
                            beginTracking(mode.name, prefs.obdName.ifBlank { addr })
                        }
                    }
                }
            } catch (e: Exception) {
                TrackerState.lastError.value = e.message
            }
            delay(3000)
        }
    }

    private fun beginTracking(source: String, deviceName: String) {
        if (running) return
        running = true
        startTs = System.currentTimeMillis()
        distanceKm = 0.0
        avgSpeed = 0.0
        maxSpeed = 0.0
        lastSpeed = 0.0
        lastSource = source
        TrackerState.status.value = TrackerStatus.RUNNING
        TrackerState.live.value = LiveTrip(
            running = true,
            startTimestamp = startTs,
            source = source,
            deviceName = deviceName
        )
        notify("正在记录 · $deviceName")

        val g = GpsTracker(this, prefs.minIntervalSec, prefs.minAccuracyMeters, prefs.minMoveMeters.toDouble())
        val ok = g.start { dist, spd, avg ->
            distanceKm = dist
            lastSpeed = spd
            avgSpeed = avg
            if (spd > maxSpeed) maxSpeed = spd
            val live = TrackerState.live.value
            TrackerState.live.value = live.copy(
                running = true,
                startTimestamp = startTs,
                distanceKm = dist,
                currentSpeedKmh = spd,
                avgSpeedKmh = avg,
                maxSpeedKmh = maxOf(spd, live.maxSpeedKmh),
                source = source,
                deviceName = deviceName
            )
        }
        gps = g
        if (!ok) TrackerState.lastError.value = "GPS 不可用"

        if (source == TriggerMode.OBD.name) {
            val addr = prefs.obdAddress.ifBlank { prefs.deviceAddress }
            val client = Elm327Client(this, addr) { data -> onObd(data) }
            elm = client
            client.start(scope)
        }
    }

    private fun onObd(data: ObdData) {
        val live = TrackerState.live.value
        TrackerState.live.value = live.copy(
            rpm = data.rpm ?: live.rpm,
            fuelLevelPct = data.fuelLevelPct ?: live.fuelLevelPct,
            note = if (data.err.isNotBlank()) data.err else live.note
        )
        if (!data.connected && running && !manual && elm != null) {
            val addr = prefs.obdAddress.ifBlank { prefs.deviceAddress }
            if (addr.isNotBlank() && !BluetoothMonitor.isEnabled(this)) {
                stopTracking()
            }
        }
    }

    private fun stopTracking() {
        if (!running) return
        running = false
        val endTs = System.currentTimeMillis()
        gps?.stop()
        gps = null
        elm?.stop()
        elm = null
        val dist = distanceKm
        val dur = (endTs - startTs) / 3600000.0
        val avg = if (dur > 0) dist / dur else avgSpeed
        if (dist > 0.03) {
            scope.launch(Dispatchers.IO) {
                repo.addTrip(
                    Trip(
                        startTimestamp = startTs,
                        endTimestamp = endTs,
                        distanceKm = dist,
                        avgSpeedKmh = if (avg.isFinite()) avg else 0.0,
                        source = lastSource,
                        deviceName = prefs.deviceName.ifBlank { prefs.obdName }
                    )
                )
            }
        }
        TrackerState.status.value = TrackerStatus.STOPPED
        TrackerState.live.value = LiveTrip()
        notify("已结束 · 等待蓝牙连接")
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "行程监控", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    private fun buildNotification(text: String): android.app.Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TripService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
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

        fun start(ctx: Context) {
            val i = Intent(ctx, TripService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i)
            } else {
                ctx.startService(i)
            }
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, TripService::class.java).setAction(ACTION_STOP))
        }

        fun recordOnce(ctx: Context) {
            ctx.startService(Intent(ctx, TripService::class.java).setAction(ACTION_RECORD_ONCE))
        }
    }
}
