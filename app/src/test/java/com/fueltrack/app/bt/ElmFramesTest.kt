package com.fueltrack.app.bt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ELM327 响应解析回归测试（v2.3）。
 * 关键点：带头（7E8…）、29 位头、多帧（0:/1:）都要能读出数据，
 * 这正是以前「连上了却没数据」的原因。
 */
class ElmFramesTest {

    @Test
    fun noHeaderSingleFrame() {
        val resp = "41 0D 32\r\r>"
        assertEquals("32", ElmFrames.dataFor(resp, "41", "0D"))
    }

    @Test
    fun elevenBitHeaderFrame() {
        // ATH1 默认打开时的典型响应：7E8 03 41 0D 32
        assertEquals("32", ElmFrames.dataFor("7E8 03 41 0D 32\r\r>", "41", "0D"))
        assertEquals("32", ElmFrames.dataFor("7E803410D32\r\r>", "41", "0D"))
    }

    @Test
    fun twentyNineBitHeaderFrame() {
        // 29 位 CAN ID：18 DA F1 10 03 41 0D 32
        assertEquals("32", ElmFrames.dataFor("18 DA F1 10 03 41 0D 32\r\r>", "41", "0D"))
        assertEquals("32", ElmFrames.dataFor("18DAF11003410D32\r\r>", "41", "0D"))
    }

    @Test
    fun multiFrameResponseIsJoined() {
        // 服务 09 PID 02（VIN）多帧：0: 49 02 01 31 47 31 / 1: 32 33 ...
        val resp = "0: 49 02 01 31 47\r1: 41 32 33 34\r2: 35 36 00 00\r\r>"
        val data = ElmFrames.dataFor(resp, "49", "02")
        assertTrue(data != null)
        assertTrue(data!!.startsWith("01"))
        assertTrue(data.contains("3137") || data.contains("31"))
    }

    @Test
    fun negativeResponseIsExplained() {
        val note = ElmFrames.negative("7F 01 12\r\r>")
        assertEquals("服务 01 被拒绝：子功能/格式不支持", note)
        assertEquals("服务 01 被拒绝：条件不满足", ElmFrames.negative("7F0122"))
    }

    @Test
    fun junkAndEchoAreIgnored() {
        // AT 命令回显、SEARCHING…、BUS INIT 等非数据行要被丢掉
        assertNull(ElmFrames.dataFor("010D\rSEARCHING...\rNO DATA\r\r>", "41", "0D"))
        assertNull(ElmFrames.dataFor("", "41", "0D"))
    }

    @Test
    fun bytesOfKeepsHeaderFrames() {
        // 克隆适配器没吃下 ATH0 时，旧解析（偶数长度过滤）会把整行丢掉
        assertEquals(
            listOf(0x41, 0x0D, 0x32),
            ElmFrames.bytesOf("7E8 03 41 0D 32\r\r>")
        )
        assertEquals(
            listOf(0x41, 0x0D, 0x32),
            ElmFrames.bytesOf("41 0D 32\r\r>")
        )
        assertEquals(
            listOf(0x41, 0x0D, 0x32),
            ElmFrames.bytesOf("18DAF11003410D32\r\r>")
        )
    }
}
