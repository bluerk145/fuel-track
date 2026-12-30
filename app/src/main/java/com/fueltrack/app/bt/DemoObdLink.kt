package com.fueltrack.app.bt

import kotlin.math.sin

/**
 * v1.5 演示模式：不连接任何硬件，用平滑变化的内置数据跑通
 * 诊断、实时数据、趋势图与故障码清除，便于验收和截图。
 *
 * v1.7 起就绪状态按真车语义给出：清码后各监测项会回到「未完成」，
 * 需要跑完一个驾驶循环才会重新完成（原来清码后立刻变完成，与真车相反）。
 */
class DemoObdLink : ObdChannel {

    override val isDemo: Boolean = true

    private var opened = false
    private var startMs = 0L
    private var milOn = true
    private val stored = mutableListOf(
        DtcCode("P0171", DtcDescriptions.describe("P0171"), DtcKind.STORED),
        // 演示一个词典里没有的厂商专用码，验证“未收录也给系统+分组”的兜底
        DtcCode("P1A2B", DtcDescriptions.describe("P1A2B"), DtcKind.STORED)
    )
    private val pending = mutableListOf(
        DtcCode("P0300", DtcDescriptions.describe("P0300"), DtcKind.PENDING)
    )
    private val permanent = mutableListOf(
        DtcCode("U3000", DtcDescriptions.describe("U3000"), DtcKind.PERMANENT)
    )

    override fun isOpen(): Boolean = opened

    override fun open(): Boolean {
        opened = true
        startMs = System.currentTimeMillis()
        return true
    }

    override fun close() {
        opened = false
    }

    override fun adapterInfo(): AdapterInfo = AdapterInfo(
        version = "ELM327 v1.5 (DEMO)",
        protocolName = "ISO 15765-4 CAN (11-bit, 500 kbit/s)"
    )

    override fun supportedPids(): Set<Int> = Pids.ALL.map { it.pid }.toSet()

    override fun readDtc(kind: DtcKind): List<DtcCode> = when (kind) {
        DtcKind.STORED -> stored.toList()
        DtcKind.PENDING -> if (milOn) pending.toList() else emptyList()
        DtcKind.PERMANENT -> permanent.toList()
    }

    override fun clearDtc(): Boolean {
        stored.clear()
        milOn = false
        return true
    }

    override fun readiness(): ReadinessStatus {
        // 有故障码时监测项已经跑过（完成）；清码后回到未完成，需要驾驶循环。
        val ran = milOn
        val items = listOf(
            ReadinessItem("失火监测", true, true),
            ReadinessItem("燃油系统", true, true),
            ReadinessItem("综合部件", true, true),
            ReadinessItem("催化器", true, ran),
            ReadinessItem("加热催化器", true, true),
            ReadinessItem("蒸发排放", true, ran),
            ReadinessItem("二次空气", false, false),
            ReadinessItem("A/C 制冷剂", false, false),
            ReadinessItem("氧传感器", true, true),
            ReadinessItem("氧传感器加热器", true, true),
            ReadinessItem("EGR 系统", false, false)
        )
        return ReadinessStatus(milOn, stored.size, items)
    }

    override fun vehicleInfo(): VehicleInfo = VehicleInfo(
        vin = "LFV2A21K7D3012345",
        calibrationId = "JMB*36761500",
        cvn = "1234ABCD",
        obdStandard = "EOBD (Euro V)",
        supportedPidCount = supportedPids().size
    )

    override fun freezeFrame(): FreezeFrame = FreezeFrame(
        dtc = "P0171",
        rpm = 1720,
        speedKmh = 42,
        coolantC = 91,
        loadPct = 28.6
    )

    override fun readPid(pid: Int): Double? {
        if (!opened) return null
        val s = (System.currentTimeMillis() - startMs) / 1000.0
        return when (pid) {
            0x04 -> 26.0 + 8.0 * sin(s / 3.0)
            0x05 -> 88.0 + 2.0 * sin(s / 5.0)
            0x06 -> 2.0 * sin(s / 2.0)
            0x07 -> 4.0 + 1.5 * sin(s / 7.0)
            0x0B -> 100.0 + 2.0 * sin(s / 8.0)
            0x0C -> 850.0 + 220.0 * sin(s * 1.5)
            0x0D -> 46.0 + 18.0 * sin(s / 4.0)
            0x0E -> 12.0 + 3.0 * sin(s / 3.0)
            0x0F -> 32.0 + sin(s / 6.0)
            0x10 -> 12.0 + 4.0 * sin(s / 2.0)
            0x11 -> 22.0 + 9.0 * sin(s / 3.0)
            0x14 -> 0.45 + 0.2 * sin(s * 2.0)
            0x2F -> 62.0 - (s % 600.0) / 600.0 * 4.0
            0x33 -> 101.0
            0x42 -> 12.4 + 0.25 * sin(s / 3.0)
            0x5E -> 3.2 + 1.1 * sin(s / 2.0)
            else -> null
        }
    }

    override fun readVoltage(): Double {
        val s = (System.currentTimeMillis() - startMs) / 1000.0
        return 12.4 + 0.25 * sin(s / 3.0)
    }
}
