package com.fueltrack.app.bt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OBD 解码回归测试（纯 JVM，不需要真机与适配器）。
 *
 * 重点盯住 v1.7 修掉的两处：就绪状态 D 字节位映射、故障码位域解码。
 */
class ObdDecodeTest {

    // ---------- 故障码解码 ----------

    @Test
    fun decodeDtc_lettersAndDigits() {
        assertEquals("P0171", decodeDtc(0x01, 0x71))
        assertEquals("P0300", decodeDtc(0x03, 0x00))
        assertEquals("P0A1F", decodeDtc(0x0A, 0x1F))
        assertEquals("C0035", decodeDtc(0x40, 0x35))
        assertEquals("C1234", decodeDtc(0x52, 0x34))
        assertEquals("B0001", decodeDtc(0x80, 0x01))
        assertEquals("U0100", decodeDtc(0xC1, 0x00))
        assertEquals("U3FFF", decodeDtc(0xFF, 0xFF))
    }

    @Test
    fun dtcDescriptions_coverCommonCodesAndIntentionalGaps() {
        assertEquals("系统过稀（第 1 排）", DtcDescriptions.describe("P0171"))
        assertEquals("节温器故障（冷却液温度低于调节温度）", DtcDescriptions.describe("P0128"))
        assertEquals("第 5 缸失火", DtcDescriptions.describe("P0305"))
        assertEquals("与发动机控制模块失去通信", DtcDescriptions.describe("U0100"))
        // 未收录时按码位字母给出所属系统，不再一律同一句文案
        assertTrue(DtcDescriptions.describe("P99XX").contains("动力系统"))
        assertTrue(DtcDescriptions.describe("B2FFF").contains("车身"))
        assertTrue(DtcDescriptions.describe("U3F00").contains("网络"))
        assertTrue(DtcDescriptions.size >= 110)
    }

    // ---------- PID 解码 ----------

    @Test
    fun pidDecoder_matchesSaeJ1979() {
        assertEquals(1726.0, PidDecoder.decode(0x0C, intArrayOf(0x1A, 0xF8))!!, 0.001)   // 转速
        assertEquals(100.0, PidDecoder.decode(0x0D, intArrayOf(0x64))!!, 0.001)          // 车速
        assertEquals(50.0, PidDecoder.decode(0x05, intArrayOf(0x5A))!!, 0.001)           // 水温
        assertEquals(0.0, PidDecoder.decode(0x06, intArrayOf(0x80))!!, 0.001)            // 短期修正
        assertEquals(-25.0, PidDecoder.decode(0x07, intArrayOf(0x60))!!, 0.001)          // 长期修正
        assertEquals(12.444, PidDecoder.decode(0x42, intArrayOf(0x30, 0x9C))!!, 0.001)   // 模块电压
        assertEquals(100.0, PidDecoder.decode(0x2F, intArrayOf(0xFF))!!, 0.001)          // 油位
        assertEquals(12.0, PidDecoder.decode(0x0E, intArrayOf(0x98))!!, 0.001)           // 点火提前角
        assertEquals(null, PidDecoder.decode(0x0C, intArrayOf(0x1A)))                    // 字节不足
    }

    // ---------- 就绪状态位映射 ----------

    @Test
    fun readiness_milFlagAndDtcCount() {
        val r = decodeReadiness(0x83, 0x00, 0x00, 0x00)
        assertTrue(r.milOn)
        assertEquals(3, r.dtcCount)

        val clean = decodeReadiness(0x00, 0x00, 0x00, 0x00)
        assertFalse(clean.milOn)
        assertEquals(0, clean.dtcCount)
    }

    @Test
    fun readiness_dByte_usesStandardBitOrder() {
        // D = 0b00000100：只有 D2 置位 → 氧传感器支持且 D3=0 表示已完成
        val d = decodeReadiness(0x00, 0x00, 0x00, 0x04)
        fun item(name: String) = d.items.first { it.name == name }

        assertTrue(item("氧传感器").supported)
        assertTrue(item("氧传感器").complete)
        // 旧实现把这里读成「氧传感器加热器」，这个断言就是防回归
        assertFalse(item("氧传感器加热器").supported)
        assertFalse(item("A/C 制冷剂").supported)
        assertFalse(item("EGR 系统").supported)

        // D = 0b11000000：EGR 支持（D6=1）但未完成（D7=1）
        val egr = decodeReadiness(0x00, 0x00, 0x00, 0xC0)
        val egrItem = egr.items.first { it.name == "EGR 系统" }
        assertTrue(egrItem.supported)
        assertFalse(egrItem.complete)
        assertFalse(egr.items.first { it.name == "氧传感器" }.supported)

        // D = 0b00000001：只有 A/C 制冷剂支持（旧实现会误判成氧传感器）
        val ac = decodeReadiness(0x00, 0x00, 0x00, 0x01)
        assertTrue(ac.items.first { it.name == "A/C 制冷剂" }.supported)
        assertFalse(ac.items.first { it.name == "氧传感器" }.supported)
    }

    @Test
    fun readiness_bAndCbytes() {
        // B = 0b00000111：失火支持+未完成，燃油系统支持，综合部件不支持
        val b = decodeReadiness(0x00, 0x07, 0x00, 0x00)
        assertTrue(b.items.first { it.name == "失火监测" }.supported)
        assertFalse(b.items.first { it.name == "失火监测" }.complete)
        assertTrue(b.items.first { it.name == "燃油系统" }.supported)
        assertFalse(b.items.first { it.name == "综合部件" }.supported)

        // C = 0b00010001：催化器支持+完成，加热催化器不支持，蒸发排放支持+完成，二次空气不支持
        val c = decodeReadiness(0x00, 0x00, 0x11, 0x00)
        assertTrue(c.items.first { it.name == "催化器" }.supported)
        assertTrue(c.items.first { it.name == "催化器" }.complete)
        assertFalse(c.items.first { it.name == "加热催化器" }.supported)
        assertTrue(c.items.first { it.name == "蒸发排放" }.supported)
        assertFalse(c.items.first { it.name == "二次空气" }.supported)
    }

    @Test
    fun readiness_alwaysReportsElevenSlots() {
        val r = decodeReadiness(0x00, 0x00, 0x00, 0x00)
        assertEquals(11, r.items.size)
    }

    // ---------- OBD 标准 ----------

    @Test
    fun obdStandardNames() {
        assertEquals("EOBD", obdStandardName(6))
        assertEquals("厂商自定义（发动机）", obdStandardName(17))
        assertEquals("厂商自定义（网络）", obdStandardName(20))
        assertNotEquals(obdStandardName(17), obdStandardName(18))
    }
}
