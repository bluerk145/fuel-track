package com.fueltrack.app.bt

/** 故障码类型：存储码（03）、待定码（07）、永久码（0A）。 */
enum class DtcKind(val label: String) {
    STORED("存储故障码"),
    PENDING("待定故障码"),
    PERMANENT("永久故障码")
}

data class DtcCode(
    val code: String,
    val description: String,
    val kind: DtcKind
)

/** 常见故障码中文释义，仅作提示，不替代专业维修判断。 */
object DtcDescriptions {
    private val map = mapOf(
        // 配气与正时
        "P0010" to "凸轮轴位置执行器电路（第 1 排）",
        "P0011" to "凸轮轴正时超前或系统性能异常（第 1 排）",
        "P0012" to "凸轮轴正时滞后（第 1 排）",
        "P0016" to "曲轴与凸轮轴位置相关性异常（第 1 排传感器 A）",
        // 进气与燃油
        "P0030" to "氧传感器加热器控制电路（第 1 排传感器 1）",
        "P0036" to "氧传感器加热器控制电路（第 1 排传感器 2）",
        "P0100" to "空气流量计电路故障",
        "P0101" to "空气流量计范围/性能异常",
        "P0102" to "空气流量计电路低输入",
        "P0103" to "空气流量计电路高输入",
        "P0106" to "进气压力传感器范围/性能异常",
        "P0107" to "进气压力传感器低输入",
        "P0108" to "进气压力传感器高输入",
        "P0110" to "进气温度传感器电路故障",
        "P0113" to "进气温度传感器电路高输入",
        "P0115" to "水温传感器电路故障",
        "P0117" to "水温传感器电路低输入",
        "P0118" to "水温传感器电路高输入",
        "P0120" to "节气门位置传感器电路故障",
        "P0121" to "节气门位置传感器范围/性能异常",
        "P0122" to "节气门位置传感器低输入",
        "P0123" to "节气门位置传感器高输入",
        "P0128" to "节温器故障（冷却液温度低于调节温度）",
        // 氧传感器
        "P0130" to "氧传感器电路故障（第 1 排传感器 1）",
        "P0131" to "氧传感器电路低电压（第 1 排传感器 1）",
        "P0132" to "氧传感器电路高电压（第 1 排传感器 1）",
        "P0133" to "氧传感器响应过慢（第 1 排传感器 1）",
        "P0134" to "氧传感器无活动（第 1 排传感器 1）",
        "P0135" to "氧传感器加热器电路故障（第 1 排传感器 1）",
        "P0136" to "氧传感器电路故障（第 1 排传感器 2）",
        "P0141" to "氧传感器加热器电路故障（第 1 排传感器 2）",
        "P0150" to "氧传感器电路故障（第 2 排传感器 1）",
        "P0153" to "氧传感器响应过慢（第 2 排传感器 1）",
        "P0155" to "氧传感器加热器电路故障（第 2 排传感器 1）",
        "P0161" to "氧传感器加热器电路故障（第 2 排传感器 2）",
        // 混合气修正
        "P0171" to "系统过稀（第 1 排）",
        "P0172" to "系统过浓（第 1 排）",
        "P0174" to "系统过稀（第 2 排）",
        "P0175" to "系统过浓（第 2 排）",
        // 喷油与点火
        "P0201" to "喷油器电路故障（第 1 缸）",
        "P0202" to "喷油器电路故障（第 2 缸）",
        "P0203" to "喷油器电路故障（第 3 缸）",
        "P0204" to "喷油器电路故障（第 4 缸）",
        "P0205" to "喷油器电路故障（第 5 缸）",
        "P0206" to "喷油器电路故障（第 6 缸）",
        "P0207" to "喷油器电路故障（第 7 缸）",
        "P0208" to "喷油器电路故障（第 8 缸）",
        "P0219" to "发动机超速",
        "P0230" to "燃油泵初级电路故障",
        "P0300" to "随机/多缸失火",
        "P0301" to "第 1 缸失火",
        "P0302" to "第 2 缸失火",
        "P0303" to "第 3 缸失火",
        "P0304" to "第 4 缸失火",
        "P0305" to "第 5 缸失火",
        "P0306" to "第 6 缸失火",
        "P0307" to "第 7 缸失火",
        "P0308" to "第 8 缸失火",
        "P0325" to "爆震传感器 1 电路故障",
        "P0335" to "曲轴位置传感器电路故障",
        "P0340" to "凸轮轴位置传感器电路故障",
        "P0350" to "点火线圈初级/次级电路故障",
        // 排放控制
        "P0401" to "EGR 流量不足",
        "P0402" to "EGR 流量过大",
        "P0403" to "EGR 控制电路故障",
        "P0420" to "催化器效率低于阈值（第 1 排）",
        "P0430" to "催化器效率低于阈值（第 2 排）",
        "P0440" to "蒸发排放系统故障",
        "P0442" to "蒸发排放系统小泄漏",
        "P0443" to "蒸发排放吹洗阀控制电路故障",
        "P0455" to "蒸发排放系统大泄漏",
        "P0456" to "蒸发排放系统极小泄漏",
        // 车速与怠速
        "P0500" to "车速传感器故障",
        "P0505" to "怠速控制系统故障",
        "P0507" to "怠速转速高于预期",
        // 电压与模块
        "P0560" to "系统电压异常",
        "P0562" to "系统电压过低",
        "P0563" to "系统电压过高",
        "P0600" to "串行通信链路故障",
        "P0601" to "控制模块存储器校验和错误",
        "P0606" to "控制模块处理器故障",
        "P0620" to "发电机控制电路故障",
        // 变速箱
        "P0700" to "变速箱控制系统故障",
        "P0715" to "输入轴/涡轮转速传感器电路故障",
        "P0720" to "输出轴转速传感器电路故障",
        "P0730" to "挡位传动比错误",
        "P0740" to "变矩器离合器电路故障",
        // 电子节气门与踏板
        "P2101" to "电子节气门执行器范围/性能异常",
        "P2106" to "电子节气门强制限制功率",
        "P2110" to "电子节气门强制限制转速",
        "P2120" to "加速踏板位置传感器 D 电路故障",
        "P2127" to "加速踏板位置传感器 E 电路低输入",
        "P2135" to "加速踏板位置传感器 A/B 电压相关性异常",
        "P2187" to "怠速时系统过稀（第 1 排）",
        "P2188" to "怠速时系统过浓（第 1 排）",
        "P2195" to "氧传感器信号偏稀（第 1 排传感器 1）",
        "P2196" to "氧传感器信号偏浓（第 1 排传感器 1）",
        "P2270" to "氧传感器信号偏稀（第 1 排传感器 2）",
        "P2271" to "氧传感器信号偏浓（第 1 排传感器 2）",
        // 车身 B 码（常见通用项）
        "B0001" to "驾驶员正面气囊第 1 级展开控制故障",
        "B0010" to "乘客正面气囊第 1 级展开控制故障",
        "B0020" to "驾驶员侧气囊展开控制故障",
        "B1000" to "车身控制模块内部故障（厂商自定义）",
        // 底盘 C 码（轮速与 ABS）
        "C0035" to "左前轮速传感器电路故障",
        "C0040" to "右前轮速传感器电路故障",
        "C0045" to "左后轮速传感器电路故障",
        "C0050" to "右后轮速传感器电路故障",
        "C0110" to "ABS 泵电机电路故障",
        // 网络 U 码（通信丢失）
        "U0001" to "高速 CAN 通信总线故障",
        "U0100" to "与发动机控制模块失去通信",
        "U0101" to "与变速箱控制模块失去通信",
        "U0121" to "与 ABS 控制模块失去通信",
        "U0140" to "与车身控制模块失去通信",
        "U0155" to "与仪表失去通信",
        "U0164" to "与空调控制模块失去通信",
        "U0184" to "与收音机失去通信",
        // 底盘 / ABS（v2.2 补充）
        "C0035" to "左前轮速传感器电路故障",
        "C0040" to "右前轮速传感器电路故障",
        "C0050" to "右后轮速传感器电路故障",
        "C0110" to "ABS 泵电机电路故障",
        "C0128" to "制动系统低压电路故障",
        "C0265" to "ABS 泵继电器电路故障",
        "C0561" to "制动控制模块被禁用（所需系统信息不可用）",
        "C0800" to "控制模块供电电路故障",
        // 车身 / 气囊（v2.2 补充）
        "B0001" to "驾驶员侧正面气囊电路故障",
        "B0010" to "乘客侧正面气囊电路故障",
        "B0020" to "驾驶员侧侧面气囊电路故障",
        "B0050" to "安全带预紧器电路故障",
        "B1000" to "控制模块内部故障",
        "B1318" to "蓄电池电压过低",
        // 网络通信（v2.2 补充）
        "U0002" to "高速 CAN 通信总线性能异常",
        "U0073" to "控制模块通信总线关闭",
        "U0102" to "与变速箱控制模块失去通信",
        "U0114" to "与四驱控制模块失去通信",
        "U0122" to "与动态稳定控制模块失去通信",
        "U0131" to "与动力转向控制模块失去通信",
        "U0151" to "与乘员保护模块失去通信",
        "U3000" to "控制模块内部故障",
        "U3003" to "蓄电池电压过低",
        // 动力系统常用码（v2.2 补充）
        "P0219" to "发动机超速（转速过高）",
        "P0500" to "车速传感器电路故障",
        "P0571" to "制动开关电路故障",
        "P0700" to "变速箱控制系统故障（变速箱请求点亮故障灯）",
        "P0706" to "变速箱档位开关范围/性能异常",
        "P0715" to "输入轴（涡轮）转速传感器电路故障",
        "P0720" to "输出轴转速传感器电路故障",
        "P0730" to "齿比不正确",
        "P0740" to "变矩器离合器电路故障",
        "P0741" to "变矩器离合器卡滞或打滑",
        "P2101" to "电子节气门执行器性能异常",
        "P2111" to "电子节气门执行器卡滞在开启位置",
        "P2122" to "节气门/踏板位置传感器 D 电路低输入",
    )

    /**
     * 故障码释义：词典里有就给具体含义；没有也给出「系统 + SAE 分组」，
     * 不再只回一句“未收录”，方便按方向排查。
     */
    fun describe(code: String): String = map[code] ?: run {
        val system = systemLabel(code)
        val group = groupLabel(code)
        "$system · $group（该码未收录具体释义，需结合数据流或维修手册判断）"
    }

    /** 该码所属系统。 */
    fun systemLabel(code: String): String = when (code.firstOrNull()?.uppercaseChar()) {
        'P' -> "动力系统（发动机/变速箱）"
        'C' -> "底盘系统（ABS/轮速/转向）"
        'B' -> "车身系统（气囊/车身电器）"
        'U' -> "网络通信（CAN/模块间）"
        else -> "未识别的系统"
    }

    /** SAE J2012 分组：P0xxx 看前两位数字，P2xxx 视为 P0xxx 的扩展，1xxx/3xxx 为厂商专用。 */
    fun groupLabel(code: String): String {
        if (code.isEmpty() || !code.first().isLetter()) return "代码格式异常，请核对读数"
        val digits = code.drop(1).takeWhile { it.isLetterOrDigit() }
        if (digits.length < 3) return "代码格式异常，请核对读数"
        // 归一到 P0xxx 形式：P2xxx 把首位换成 0（P2300 ↔ P0300）
        val normalized = when (digits[0]) {
            '0' -> digits
            '2' -> "0" + digits.substring(1)
            else -> null
        }
        return when {
            normalized != null -> groupOf(normalized.substring(0, 2))
            digits[0] == '1' -> "厂商专用代码（含义由车厂定义）"
            digits[0] == '3' -> "厂商专用扩展代码（点火/失火类）"
            else -> "SAE 保留或厂商专用代码"
        }
    }

    private fun groupOf(two: String): String = when (two) {
        "00" -> "燃油与空气计量（辅助）"
        "01" -> "燃油与空气计量"
        "02" -> "燃油喷射系统"
        "03" -> "点火系统 / 失火监测"
        "04" -> "辅助排放控制（催化器/EVAP/EGR）"
        "05" -> "车速与怠速控制"
        "06" -> "ECU 输出电路"
        "07" -> "变速箱控制"
        "08" -> "变速箱控制（换挡/传动比）"
        "09" -> "变速箱与其他动力总成"
        else -> "动力总成辅助分组"
    }

    val size: Int get() = map.size
}

/** 就绪状态单项：supported 表示车辆是否支持该项监测。 */
data class ReadinessItem(
    val name: String,
    val supported: Boolean,
    val complete: Boolean
)

data class ReadinessStatus(
    val milOn: Boolean,
    val dtcCount: Int,
    val items: List<ReadinessItem>
)

data class VehicleInfo(
    val vin: String? = null,
    val calibrationId: String? = null,
    val cvn: String? = null,
    val obdStandard: String? = null,
    val supportedPidCount: Int = 0
)

data class FreezeFrame(
    val dtc: String? = null,
    val rpm: Int? = null,
    val speedKmh: Int? = null,
    val coolantC: Int? = null,
    val loadPct: Double? = null
)

data class AdapterInfo(
    val version: String? = null,
    val protocolName: String? = null,
    /** v2.4：车辆 ECU 是否有 OBD 响应（适配器能回 AT 命令不代表车在回数据）。 */
    val ecuResponding: Boolean = false
)

data class BatteryState(
    val current: Double? = null,
    val min: Double? = null,
    val max: Double? = null
)

/** 一键检测中的单条结论。 */
data class DiagCheck(
    val label: String,
    val value: String,
    val ok: Boolean
)

/** 一个 OBD PID 的展示定义。 */
data class PidSpec(
    val pid: Int,
    val label: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val decimals: Int
)

object Pids {
    /** 实时数据页的 16 个 PID。 */
    val ALL: List<PidSpec> = listOf(
        PidSpec(0x0C, "转速", "rpm", 0.0, 7000.0, 0),
        PidSpec(0x0D, "车速", "km/h", 0.0, 220.0, 0),
        PidSpec(0x05, "水温", "°C", -40.0, 120.0, 0),
        PidSpec(0x04, "发动机负荷", "%", 0.0, 100.0, 1),
        PidSpec(0x11, "节气门", "%", 0.0, 100.0, 1),
        PidSpec(0x0F, "进气温度", "°C", -40.0, 80.0, 0),
        PidSpec(0x0B, "进气压力", "kPa", 0.0, 255.0, 0),
        PidSpec(0x10, "空气流量", "g/s", 0.0, 300.0, 1),
        PidSpec(0x0E, "点火提前角", "°", -64.0, 64.0, 1),
        PidSpec(0x06, "短期燃油修正", "%", -100.0, 100.0, 1),
        PidSpec(0x07, "长期燃油修正", "%", -100.0, 100.0, 1),
        PidSpec(0x2F, "油位", "%", 0.0, 100.0, 0),
        PidSpec(0x42, "控制模块电压", "V", 0.0, 16.0, 2),
        PidSpec(0x5E, "燃油消耗率", "L/h", 0.0, 50.0, 2),
        PidSpec(0x14, "氧传感器电压", "V", 0.0, 1.0, 2),
        PidSpec(0x33, "大气压力", "kPa", 0.0, 110.0, 0)
    )

    val DEFAULT_SELECTED: Set<Int> = setOf(0x0C, 0x0D, 0x05, 0x04, 0x11, 0x42)

    fun byPid(pid: Int): PidSpec? = ALL.firstOrNull { it.pid == pid }
}

/** 把 PID 原始数据字节解码为物理量。 */
object PidDecoder {
    fun decode(pid: Int, b: IntArray): Double? = when (pid) {
        0x04 -> b.getOrNull(0)?.let { it * 100.0 / 255.0 }
        0x05 -> b.getOrNull(0)?.let { it - 40.0 }
        0x06, 0x07 -> b.getOrNull(0)?.let { it / 1.28 - 100.0 }
        0x0B -> b.getOrNull(0)?.toDouble()
        0x0C -> b.u16()?.let { it / 4.0 }
        0x0D -> b.getOrNull(0)?.toDouble()
        0x0E -> b.getOrNull(0)?.let { it / 2.0 - 64.0 }
        0x0F -> b.getOrNull(0)?.let { it - 40.0 }
        0x10 -> b.u16()?.let { it / 100.0 }
        0x11 -> b.getOrNull(0)?.let { it * 100.0 / 255.0 }
        0x14 -> b.getOrNull(0)?.let { it / 200.0 }
        0x2F -> b.getOrNull(0)?.let { it * 100.0 / 255.0 }
        0x33 -> b.getOrNull(0)?.toDouble()
        0x42 -> b.u16()?.let { it / 1000.0 }
        0x5E -> b.u16()?.let { it / 20.0 }
        else -> null
    }

    private fun IntArray.u16(): Int? =
        if (size >= 2) this[0] * 256 + this[1] else null
}

/**
 * 把两个字节解码为标准 OBD 故障码，例如 0x01,0x71 -> P0171。
 */
fun decodeDtc(b1: Int, b2: Int): String {
    val letter = when ((b1 shr 6) and 0x03) {
        0 -> 'P'
        1 -> 'C'
        2 -> 'B'
        else -> 'U'
    }
    val d1 = (b1 shr 4) and 0x03
    val d2 = b1 and 0x0F
    return "%c%d%X%X%X".format(letter, d1, d2, (b2 shr 4) and 0x0F, b2 and 0x0F)
}

/** PID 0x1C 返回的 OBD 标准编号释义。 */
fun obdStandardName(code: Int): String = when (code) {
    1 -> "OBD-II (CARB)"
    2 -> "OBD-II (EPA)"
    3 -> "OBD 与 OBD-II"
    4 -> "OBD-I"
    5 -> "非 OBD 合规"
    6 -> "EOBD"
    7 -> "EOBD 与 OBD-II"
    8 -> "EOBD 与 OBD"
    9 -> "EOBD、OBD 与 OBD-II"
    10 -> "JOBD"
    11 -> "JOBD 与 OBD-II"
    12 -> "JOBD 与 EOBD"
    13 -> "JOBD、EOBD 与 OBD-II"
    14 -> "重型发动机 OBD"
    15 -> "重型发动机 OBD 与 EOBD"
    16 -> "重型发动机 OBD 与 JOBD"
    17 -> "厂商自定义（发动机）"
    18 -> "厂商自定义（底盘）"
    19 -> "厂商自定义（车身）"
    20 -> "厂商自定义（网络）"
    else -> "标准代码 $code"
}

/**
 * 按 SAE J1979 解码模式 01 PID 01 的四个数据字节为就绪状态。
 *
 * 位布局：
 * - A：bit7 = MIL，bit0-6 = 故障码数量
 * - B：0/1 失火监测，2/3 燃油系统，4/5 综合部件
 * - C：0/1 催化器，2/3 加热催化器，4/5 蒸发排放，6/7 二次空气
 * - D：0/1 A/C 制冷剂，2/3 氧传感器，4/5 氧传感器加热器，6/7 EGR
 *
 * 每组的低位是「该监测项是否支持」，高位是「是否未完成」。
 */
fun decodeReadiness(a: Int, b: Int, c: Int, d: Int): ReadinessStatus {
    val items = mutableListOf<ReadinessItem>()

    fun add(name: String, availBit: Int, incompleteBit: Int, value: Int) {
        val supported = (value and (1 shl availBit)) != 0
        val incomplete = (value and (1 shl incompleteBit)) != 0
        items += ReadinessItem(name, supported, supported && !incomplete)
    }

    add("失火监测", 0, 1, b)
    add("燃油系统", 2, 3, b)
    add("综合部件", 4, 5, b)
    add("催化器", 0, 1, c)
    add("加热催化器", 2, 3, c)
    add("蒸发排放", 4, 5, c)
    add("二次空气", 6, 7, c)
    add("A/C 制冷剂", 0, 1, d)
    add("氧传感器", 2, 3, d)
    add("氧传感器加热器", 4, 5, d)
    add("EGR 系统", 6, 7, d)

    return ReadinessStatus(
        milOn = (a and 0x80) != 0,
        dtcCount = a and 0x7F,
        items = items
    )
}
