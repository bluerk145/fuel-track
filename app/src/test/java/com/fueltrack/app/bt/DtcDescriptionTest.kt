package com.fueltrack.app.bt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 故障码释义：已收录给具体含义，未收录也给系统 + 分组（v2.2）。 */
class DtcDescriptionTest {

    @Test
    fun knownCodesHaveSpecificText() {
        assertEquals("系统过稀（第 1 排）", DtcDescriptions.describe("P0171"))
        assertEquals("随机/多缸失火", DtcDescriptions.describe("P0300"))
        assertEquals("左前轮速传感器电路故障", DtcDescriptions.describe("C0035"))
        assertEquals("与发动机控制模块失去通信", DtcDescriptions.describe("U0100"))
    }

    @Test
    fun unknownCodeStillDescribesSystemAndGroup() {
        // 厂商专用码：词典没有，但要说明是厂商定义 + 动力系统
        val vendor = DtcDescriptions.describe("P1A2B")
        assertTrue(vendor.contains("动力系统"))
        assertTrue(vendor.contains("厂商专用"))

        // P03xx 未知码：点火/失火分组
        val ignition = DtcDescriptions.describe("P0399")
        assertTrue(ignition.contains("点火系统"))
    }

    @Test
    fun systemLabelsCoverAllLetters() {
        assertEquals("动力系统（发动机/变速箱）", DtcDescriptions.systemLabel("P0300"))
        assertEquals("底盘系统（ABS/轮速/转向）", DtcDescriptions.systemLabel("C0035"))
        assertEquals("车身系统（气囊/车身电器）", DtcDescriptions.systemLabel("B1000"))
        assertEquals("网络通信（CAN/模块间）", DtcDescriptions.systemLabel("U3000"))
    }

    @Test
    fun groupLabelsFollowSaeRanges() {
        assertEquals("点火系统 / 失火监测", DtcDescriptions.groupLabel("P0300"))
        assertEquals("燃油与空气计量", DtcDescriptions.groupLabel("P0100"))
        assertEquals("变速箱控制", DtcDescriptions.groupLabel("P0700"))
        assertEquals("变速箱与其他动力总成", DtcDescriptions.groupLabel("P0999"))
        assertEquals("厂商专用代码（含义由车厂定义）", DtcDescriptions.groupLabel("P1234"))
        assertEquals("厂商专用代码（含义由车厂定义）", DtcDescriptions.groupLabel("C1234"))
        assertEquals("点火系统 / 失火监测", DtcDescriptions.groupLabel("P2300"))
        assertTrue(DtcDescriptions.groupLabel("PX").contains("格式异常"))
    }

    @Test
    fun dictionaryCoversCommonSystems() {
        assertTrue(DtcDescriptions.size > 120)
        // 每类都至少有一条，保证演示与常见车都能显示具体含义
        assertTrue(DtcDescriptions.describe("C0561").contains("制动控制模块"))
        assertTrue(DtcDescriptions.describe("B0001").contains("气囊"))
        assertTrue(DtcDescriptions.describe("U0155").contains("仪表"))
    }
}
