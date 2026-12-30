package com.fueltrack.app.track

import com.fueltrack.app.data.BandStat
import com.fueltrack.app.data.FuelSource
import com.fueltrack.app.data.SpeedBand

/**
 * OBD 油耗计算与分段统计。
 *
 * 油耗优先用 PID 5E（燃油消耗率 L/h）；没有就用 PID 10（空气流量 g/s）按
 * 理论空燃比 14.7 与汽油密度 745 g/L 换算；两者都没有时，退回行程级“油位差”。
 */
object FuelFormulas {

    const val AFR_GASOLINE = 14.7
    const val GASOLINE_DENSITY_G_PER_L = 745.0

    /** 空气流量 g/s → 燃油 L/h。 */
    fun litersPerHourFromMaf(mafGps: Double, afr: Double = AFR_GASOLINE): Double {
        if (!mafGps.isFinite() || mafGps <= 0.0 || afr <= 0.0) return 0.0
        return mafGps / afr / GASOLINE_DENSITY_G_PER_L * 3600.0
    }

    /** 车速分段，边界：≤3 怠速/滑行，<40 低速，<80 中速，其余高速。 */
    fun bandOf(speedKmh: Double): SpeedBand = when {
        !speedKmh.isFinite() || speedKmh <= 3.0 -> SpeedBand.IDLE
        speedKmh < 40.0 -> SpeedBand.LOW
        speedKmh < 80.0 -> SpeedBand.MEDIUM
        else -> SpeedBand.HIGH
    }

    /** 百公里油耗；里程不足 0.1 km 时不给值。 */
    fun lPer100Km(liters: Double, distanceKm: Double): Double? =
        if (distanceKm >= 0.1 && liters > 0.0) liters / distanceKm * 100.0 else null

    /** 油位变化 → 升数：Δ% × 油箱容量 ÷ 100（只算上升，下降返回 0）。 */
    fun litersFromLevelDelta(startPct: Double, endPct: Double, tankLiters: Double): Double {
        if (!tankLiters.isFinite() || tankLiters <= 0.0) return 0.0
        val delta = endPct - startPct
        if (!delta.isFinite() || delta <= 0.0) return 0.0
        return delta / 100.0 * tankLiters
    }

    /** 油位是否明显上升（视为途中加油），默认阈值 3%。 */
    fun detectsRefuel(startPct: Double, endPct: Double, thresholdPct: Double = 3.0): Boolean =
        (endPct - startPct) >= thresholdPct
}

/**
 * 按车速分档累计里程、耗油与时长。
 * 每次 OBD 采样调用一次 [add]，采样间隔作为 dt；间隔过大的（断连重连）由调用方丢弃。
 */
class FuelAccumulator {

    private val distance = mutableMapOf<SpeedBand, Double>()
    private val liters = mutableMapOf<SpeedBand, Double>()
    private val seconds = mutableMapOf<SpeedBand, Long>()
    private var lastSource = FuelSource.NONE

    val source: FuelSource get() = lastSource

    fun add(
        speedKmh: Double,
        dtSeconds: Double,
        litersPerHour: Double?,
        source: FuelSource = FuelSource.NONE
    ) {
        if (!dtSeconds.isFinite() || dtSeconds <= 0.0) return
        val band = FuelFormulas.bandOf(speedKmh)
        val km = if (speedKmh.isFinite() && speedKmh > 0.0) speedKmh * dtSeconds / 3600.0 else 0.0
        distance[band] = (distance[band] ?: 0.0) + km
        seconds[band] = (seconds[band] ?: 0L) + dtSeconds.toLong().coerceAtLeast(0L)
        if (litersPerHour != null && litersPerHour.isFinite() && litersPerHour > 0.0) {
            liters[band] = (liters[band] ?: 0.0) + litersPerHour * dtSeconds / 3600.0
            if (source != FuelSource.NONE) lastSource = source
        }
    }

    fun snapshot(): List<BandStat> = SpeedBand.entries.map { band ->
        BandStat(

            band = band,
            distanceKm = distance[band] ?: 0.0,
            liters = liters[band] ?: 0.0,
            seconds = seconds[band] ?: 0L
        )
    }

    val totalDistanceKm: Double get() = distance.values.sum()
    val totalLiters: Double get() = liters.values.sum()
    val averageLPer100Km: Double? get() = FuelFormulas.lPer100Km(totalLiters, totalDistanceKm)

    fun clear() {
        distance.clear()
        liters.clear()
        seconds.clear()
        lastSource = FuelSource.NONE
    }
}

/** 把若干分档数据合并成「总平均」。 */
fun List<BandStat>.combined(): BandStat = BandStat(
    band = SpeedBand.IDLE,
    distanceKm = sumOf { it.distanceKm },
    liters = sumOf { it.liters },
    seconds = sumOf { it.seconds }
)
