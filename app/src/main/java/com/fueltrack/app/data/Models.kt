package com.fueltrack.app.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class FillUp(
    val id: Long = 0L,
    val timestamp: Long,
    val odometerKm: Double,
    val liters: Double,
    val pricePerLiter: Double,
    val totalCost: Double,
    val fuelType: String = "92#",
    val note: String = ""
)

data class Trip(
    val id: Long = 0L,
    val startTimestamp: Long,
    val endTimestamp: Long,
    val distanceKm: Double,
    val avgSpeedKmh: Double,
    val source: String,
    val deviceName: String
)

data class LiveTrip(
    val running: Boolean = false,
    val startTimestamp: Long = 0L,
    val distanceKm: Double = 0.0,
    val currentSpeedKmh: Double = 0.0,
    val avgSpeedKmh: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val source: String = "",
    val deviceName: String = "",
    val rpm: Int? = null,
    val fuelLevelPct: Double? = null,
    val note: String = ""
)

enum class TriggerMode { HANDSFREE, OBD }

enum class TrackerStatus { STOPPED, WAITING, RUNNING }

data class Stats(
    val fillCount: Int = 0,
    val tripCount: Int = 0,
    val totalKm: Double = 0.0,
    val gpsKm: Double = 0.0,
    val totalLiters: Double = 0.0,
    val totalCost: Double = 0.0,
    val lPer100Km: Double? = null,
    val costPerKm: Double? = null
)

object Geo {
    private const val R = 6371000.0

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * R * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}
