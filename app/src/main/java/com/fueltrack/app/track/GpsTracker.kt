package com.fueltrack.app.track

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.fueltrack.app.data.TrackPoint
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.fueltrack.app.data.Geo
import kotlin.math.roundToInt

class GpsTracker(
    private val ctx: Context,
    private val intervalSec: Int,
    private val minAccuracyM: Int,
    private val minMoveM: Double
) {
    private var manager: LocationManager? = null
    private var listener: LocationListener? = null
    private var last: Location? = null
    private var startTs: Long = 0L
    private var distanceM: Double = 0.0
    private var maxSpeed: Double = 0.0
    // v2.1：整段轨迹点，行程结束时入库，用于回看路线
    private val route = mutableListOf<TrackPoint>()
    private var distanceKmRaw: Double = 0.0

    @SuppressLint("MissingPermission")
    fun start(onUpdate: (distanceKm: Double, speedKmh: Double, avgKmh: Double) -> Unit): Boolean {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        if (lm.getProvider(LocationManager.GPS_PROVIDER) == null) return false
        stop()
        manager = lm
        last = null
        distanceM = 0.0
        maxSpeed = 0.0
        distanceKmRaw = 0.0
        route.clear()
        startTs = System.currentTimeMillis()
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val prev = last
                if (location.hasAccuracy() && location.accuracy > minAccuracyM) return
                if (prev == null) {
                    last = location
                    addRoutePoint(location)
                    onUpdate(0.0, location.speed * 3.6, 0.0)
                    return
                }
                val d = Geo.haversineMeters(
                    prev.latitude, prev.longitude, location.latitude, location.longitude
                )
                if (d < minMoveM) return
                distanceM += d
                last = location
                addRoutePoint(location)
                distanceKmRaw = distanceM / 1000.0
                val spd = location.speed * 3.6
                if (spd > maxSpeed) maxSpeed = spd
                val hours = ((System.currentTimeMillis() - startTs) / 3600000.0).coerceAtLeast(0.0001)
                onUpdate(distanceM / 1000.0, spd, (distanceM / 1000.0) / hours)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
            }

            override fun onProviderEnabled(provider: String) {
            }

            override fun onProviderDisabled(provider: String) {
            }
        }
        try {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                (intervalSec.coerceIn(1, 60) * 1000).toLong(),
                0f,
                l,
                Looper.getMainLooper()
            )
            listener = l
            return true
        } catch (e: SecurityException) {
            return false
        }
    }

    /** 轨迹点超上限时隔点抽稀，避免长行程把数据库塞爆。 */
    private fun addRoutePoint(location: Location) {
        route += TrackPoint(location.latitude, location.longitude)
        if (route.size > MAX_ROUTE_POINTS) {
            val trimmed = route.filterIndexed { index, _ -> index % 2 == 0 }
            route.clear()
            route.addAll(trimmed)
        }
    }

    fun routePoints(): List<TrackPoint> = route.toList()

    fun stop() {
        val lm = manager
        val l = listener
        if (lm != null && l != null) {
            try { lm.removeUpdates(l) } catch (e: Exception) { }
        }
        listener = null
        manager = null
    }

    fun distanceKm(): Double = (distanceM / 1000.0 * 100).roundToInt() / 100.0

    /** 未取整的里程（入库用，避免长行程被截断）。 */
    fun distanceKmExact(): Double = distanceKmRaw
    fun elapsedMs(): Long = if (startTs == 0L) 0L else System.currentTimeMillis() - startTs

    companion object {
        const val MAX_ROUTE_POINTS = 2400
    }
}
