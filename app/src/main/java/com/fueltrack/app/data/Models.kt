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
    val note: String = "",
    val source: FillSource = FillSource.MANUAL,
    val levelPct: Double? = null
) {
    /** 单价/金额可能未填（0 表示待补）。 */
    val hasPrice: Boolean get() = pricePerLiter > 0.0
}

/** 加油记录的来源：手动录入，或 OBD 读油位自动识别。 */
enum class FillSource(val label: String) {
    MANUAL("手动"),
    OBD("OBD 油位")
}

data class TrackPoint(val lat: Double, val lng: Double)

/** 路线点串的编解码（存一行 TEXT，按 "lat,lng;lat,lng" 紧凑保存）。 */
object RouteCodec {
    fun encode(points: List<TrackPoint>): String =
        points.joinToString(";") { "%.6f,%.6f".format(it.lat, it.lng) }

    fun decode(raw: String?): List<TrackPoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(";").mapNotNull { pair ->
            val parts = pair.split(",")
            if (parts.size != 2) return@mapNotNull null
            val lat = parts[0].toDoubleOrNull() ?: return@mapNotNull null
            val lng = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            TrackPoint(lat, lng)
        }
    }

    /** 路线长度（沿点的折线距离，km）。 */
    fun totalKm(points: List<TrackPoint>): Double {
        if (points.size < 2) return 0.0
        var meters = 0.0
        for (i in 1 until points.size) {
            meters += Geo.haversineMeters(
                points[i - 1].lat, points[i - 1].lng, points[i].lat, points[i].lng
            )
        }
        return meters / 1000.0
    }
}

data class Trip(
    val id: Long = 0L,
    val startTimestamp: Long,
    val endTimestamp: Long,
    val distanceKm: Double,
    val avgSpeedKmh: Double,
    val source: String,
    val deviceName: String,
    val startFuelLevelPct: Double? = null,
    val endFuelLevelPct: Double? = null,
    val estimatedFuelLiters: Double? = null,
    val estimatedLPer100Km: Double? = null,
    val route: List<TrackPoint> = emptyList()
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
    val startFuelLevelPct: Double? = null,
    val endFuelLevelPct: Double? = null,
    val estimatedFuelLiters: Double? = null,
    val estimatedLPer100Km: Double? = null,
    val fuelRateLph: Double? = null,
    val fuelSource: FuelSource = FuelSource.NONE,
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

/** OBD 油耗分段：按车速划分（低速 < 40 km/h，中速 40–80，高速 ≥ 80，怠速 ≤ 3）。 */
enum class SpeedBand(val label: String) {
    IDLE("怠速/滑行"),
    LOW("低速"),
    MEDIUM("中速"),
    HIGH("高速")
}

/** 油耗数据的来源，优先级从高到低。 */
enum class FuelSource(val label: String) {
    FUEL_RATE("燃油消耗率 PID 5E"),
    MAF("空气流量 PID 10"),
    FUEL_LEVEL("油位差 PID 2F"),
    NONE("未获取")
}

/** 一个车速分档的累计数据。 */
data class BandStat(
    val band: SpeedBand,
    val distanceKm: Double = 0.0,
    val liters: Double = 0.0,
    val seconds: Long = 0L
) {
    /** 里程太小时不给油耗，避免零点几升除出几百的怪数。 */
    val lPer100Km: Double?
        get() = if (distanceKm >= 0.1 && liters > 0.0) liters / distanceKm * 100.0 else null

    val minutes: Double get() = seconds / 60.0
}
