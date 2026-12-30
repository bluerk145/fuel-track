package com.fueltrack.app.track

import com.fueltrack.app.data.BandStat
import com.fueltrack.app.data.FuelSource
import com.fueltrack.app.data.SpeedBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** OBD 分段油耗的计算与分档回归测试（纯 JVM）。 */
class FuelCalculatorTest {

    @Test
    fun mafToFuelRate_usesStoichiometricRatio() {
        // 14.7 g/s 空气 ≈ 1 g/s 燃油 ≈ 3600/745 = 4.832 L/h
        assertEquals(4.8322, FuelFormulas.litersPerHourFromMaf(14.7), 0.001)
        assertEquals(0.0, FuelFormulas.litersPerHourFromMaf(0.0), 0.0001)
        assertEquals(0.0, FuelFormulas.litersPerHourFromMaf(-5.0), 0.0001)
        assertEquals(0.0, FuelFormulas.litersPerHourFromMaf(Double.NaN), 0.0001)
    }

    @Test
    fun bandBoundaries() {
        assertEquals(SpeedBand.IDLE, FuelFormulas.bandOf(0.0))
        assertEquals(SpeedBand.IDLE, FuelFormulas.bandOf(3.0))
        assertEquals(SpeedBand.LOW, FuelFormulas.bandOf(3.1))
        assertEquals(SpeedBand.LOW, FuelFormulas.bandOf(39.9))
        assertEquals(SpeedBand.MEDIUM, FuelFormulas.bandOf(40.0))
        assertEquals(SpeedBand.MEDIUM, FuelFormulas.bandOf(79.9))
        assertEquals(SpeedBand.HIGH, FuelFormulas.bandOf(80.0))
        assertEquals(SpeedBand.HIGH, FuelFormulas.bandOf(120.0))
        assertEquals(SpeedBand.IDLE, FuelFormulas.bandOf(Double.NaN))
    }

    @Test
    fun lPer100Km_needsEnoughDistance() {
        assertNull(FuelFormulas.lPer100Km(0.5, 0.05))
        assertEquals(20.0, FuelFormulas.lPer100Km(0.1, 0.5)!!, 0.0001)
    }

    @Test
    fun accumulator_splitsByBand() {
        val acc = FuelAccumulator()
        // 低速 30 km/h 跑 60 秒，6 L/h
        acc.add(30.0, 60.0, 6.0, FuelSource.FUEL_RATE)
        // 高速 100 km/h 跑 60 秒，8 L/h
        acc.add(100.0, 60.0, 8.0, FuelSource.FUEL_RATE)

        val snap = acc.snapshot()
        assertEquals(4, snap.size)
        val low = snap.first { it.band == SpeedBand.LOW }
        val high = snap.first { it.band == SpeedBand.HIGH }

        assertEquals(0.5, low.distanceKm, 1e-6)
        assertEquals(0.1, low.liters, 1e-6)
        assertEquals(20.0, low.lPer100Km!!, 1e-6)
        assertEquals(60L, low.seconds)

        assertEquals(1.6666667, high.distanceKm, 1e-6)
        assertEquals(0.1333333, high.liters, 1e-6)
        assertEquals(8.0, high.lPer100Km!!, 1e-6)

        assertEquals(0.0, snap.first { it.band == SpeedBand.MEDIUM }.distanceKm, 1e-9)
        assertEquals(FuelSource.FUEL_RATE, acc.source)
    }

    @Test
    fun accumulator_averageAcrossBands() {
        val acc = FuelAccumulator()
        acc.add(30.0, 60.0, 6.0, FuelSource.MAF)
        acc.add(100.0, 60.0, 8.0, FuelSource.MAF)
        assertEquals(2.1666667, acc.totalDistanceKm, 1e-6)
        assertEquals(0.2333333, acc.totalLiters, 1e-6)
        // 0.2333 / 2.1667 * 100
        assertEquals(10.7692308, acc.averageLPer100Km!!, 1e-5)
    }

    @Test
    fun accumulator_idleCountsFuelButNoDistance() {
        val acc = FuelAccumulator()
        acc.add(0.0, 120.0, 1.2, FuelSource.FUEL_RATE)
        val idle = acc.snapshot().first { it.band == SpeedBand.IDLE }
        assertEquals(0.0, idle.distanceKm, 1e-9)
        assertEquals(0.04, idle.liters, 1e-6)
        assertNull(idle.lPer100Km)
        // 没有里程时平均油耗不给值
        assertNull(acc.averageLPer100Km)
    }

    @Test
    fun accumulator_ignoresBadSamples() {
        val acc = FuelAccumulator()
        acc.add(60.0, 0.0, 5.0)
        acc.add(60.0, -1.0, 5.0)
        assertEquals(0.0, acc.totalDistanceKm, 1e-9)
        assertEquals(0.0, acc.totalLiters, 1e-9)
        assertEquals(4, acc.snapshot().size)

        // 没有油耗数据时只累计里程和时长
        acc.add(60.0, 60.0, null)
        assertTrue(acc.totalDistanceKm > 0.9)
        assertEquals(0.0, acc.totalLiters, 1e-9)
        assertEquals(FuelSource.NONE, acc.source)
    }

    @Test
    fun combined_sumsBands() {
        val stats = listOf(
            BandStat(SpeedBand.LOW, distanceKm = 1.0, liters = 0.2, seconds = 60),
            BandStat(SpeedBand.HIGH, distanceKm = 3.0, liters = 0.3, seconds = 120)
        )
        val total = stats.combined()
        assertEquals(4.0, total.distanceKm, 1e-9)
        assertEquals(0.5, total.liters, 1e-9)
        assertEquals(180L, total.seconds)
        assertEquals(12.5, total.lPer100Km!!, 1e-9)
        assertFalse(stats.first { it.band == SpeedBand.LOW }.lPer100Km == null)
    }

    @Test
    fun levelDeltaToLiters() {
        // 50L 油箱，油位 30% → 83%：53% × 50 = 26.5 L
        assertEquals(26.5, FuelFormulas.litersFromLevelDelta(30.0, 83.0, 50.0), 1e-9)
        // 油位下降不算加油量
        assertEquals(0.0, FuelFormulas.litersFromLevelDelta(60.0, 40.0, 50.0), 1e-9)
        // 油箱容量无效时给 0，避免除零/负数
        assertEquals(0.0, FuelFormulas.litersFromLevelDelta(30.0, 83.0, 0.0), 1e-9)
    }

    @Test
    fun refuelDetectionThreshold() {
        assertTrue(FuelFormulas.detectsRefuel(20.0, 23.0))
        assertFalse(FuelFormulas.detectsRefuel(20.0, 22.9))
        assertFalse(FuelFormulas.detectsRefuel(60.0, 30.0))
    }
}
