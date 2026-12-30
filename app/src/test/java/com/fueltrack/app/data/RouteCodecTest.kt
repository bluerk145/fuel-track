package com.fueltrack.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 行程路线点编解码与路线长度回归测试（纯 JVM）。 */
class RouteCodecTest {

    @Test
    fun encodeDecodeRoundTrip() {
        val points = listOf(
            TrackPoint(31.230416, 121.473701),
            TrackPoint(31.231000, 121.474000),
            TrackPoint(31.231500, 121.475200)
        )
        val raw = RouteCodec.encode(points)
        assertEquals("31.230416,121.473701;31.231000,121.474000;31.231500,121.475200", raw)
        val back = RouteCodec.decode(raw)
        assertEquals(3, back.size)
        assertEquals(31.230416, back[0].lat, 1e-6)
        assertEquals(121.4752, back[2].lng, 1e-6)
    }

    @Test
    fun decodeToleratesGarbage() {
        assertTrue(RouteCodec.decode(null).isEmpty())
        assertTrue(RouteCodec.decode("").isEmpty())
        val mixed = RouteCodec.decode("31.2,121.4;bad;31.3,121.5")
        assertEquals(2, mixed.size)
        assertEquals(31.2, mixed[0].lat, 1e-9)
        assertEquals(31.3, mixed[1].lat, 1e-9)
    }

    @Test
    fun totalKmFollowsPolyline() {
        val points = listOf(
            TrackPoint(31.0000, 121.0000),
            TrackPoint(31.0010, 121.0000),
            TrackPoint(31.0020, 121.0000)
        )
        val km = RouteCodec.totalKm(points)
        assertEquals(0.2224, km, 0.002)
        assertEquals(0.0, RouteCodec.totalKm(emptyList()), 1e-9)
        assertEquals(0.0, RouteCodec.totalKm(listOf(TrackPoint(31.0, 121.0))), 1e-9)
    }
}
