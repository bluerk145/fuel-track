package com.fueltrack.app.bt

/**
 * OBD 通道抽象：真实 ELM327 与演示模式共用同一套高层接口，
 * 便于诊断页与数据页在无硬件时也能完整跑通。
 *
 * 所有方法都是阻塞调用，调用方需要放在 IO 线程并自行串行化。
 */
interface ObdChannel {
    val isDemo: Boolean

    /**
     * ECU 最近一轮被拒绝请求的说明（如「ECU 拒绝 03：当前条件不满足」）。
     * 用来把「车辆不支持 / 当前条件不允许」和「真的没读到」区分开。
     */
    val lastResponseNote: String?
        get() = null

    /** v2.7：某个 PID 最近一次的原始响应（用于解释「为什么这一项不显示」）。 */
    fun rawFor(pid: Int): String? = null
    fun clearNotes() {}


    fun isOpen(): Boolean

    /** 建立连接并完成 ELM327 初始化，成功返回 true。 */
    fun open(): Boolean

    fun close()

    fun adapterInfo(): AdapterInfo

    /** 通过 0100/0120/0140 探测支持的 PID 集合。 */
    fun supportedPids(): Set<Int>

    fun readDtc(kind: DtcKind): List<DtcCode>

    fun clearDtc(): Boolean

    fun readiness(): ReadinessStatus?

    fun vehicleInfo(): VehicleInfo

    fun freezeFrame(): FreezeFrame

    /** 读取一个 PID 的物理量，失败返回 null。 */
    fun readPid(pid: Int): Double?

    /** 读取电瓶电压（优先 0142，其次 ATRV）。 */
    fun readVoltage(): Double?
}
