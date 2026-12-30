package com.fueltrack.app.bt

/**
 * ELM327 响应的解析（v2.3）。
 *
 * 同一个适配器在不同设置下回来的格式差很多：
 *  - `ATH0`（关头）：`41 0D 00`
 *  - `ATH1`（默认开）：`7E8 03 41 0D 00`（11 位 CAN ID）或 `18 DA F1 10 03 41 0D 00`（29 位）
 *  - 多帧：`0: 49 02 01 …` / `1: …` 分帧编号前缀
 * 以前的代码只认「以 41 开头」的行，凡是带头或多帧前缀的响应全被当成没数据。
 */
object ElmFrames {
    /**
     * v2.4：把响应拆成数据字节，能自动去掉 CAN 标识（11 位 / 29 位）。
     *
     * 原来诊断页用的是「按行过滤纯十六进制且偶数长度」的老解析：
     * 一旦适配器没吃下 `ATH0`（克隆固件很常见），回来的 `7E8 03 41 0D 32`
     * 去掉空格后是 12 位奇数长度，整行被丢弃 → 支持 PID 显示 0 个、故障码 0 个。
     */
    fun bytesOf(response: String): List<Int> {
        val joined = frames(response).joinToString("") { stripLengthByte(stripCanId(it)) }
        return joined.chunked(2).mapNotNull { it.toIntOrNull(16) }
    }

    /** 去掉帧首的 CAN 标识：`7E8`/`7DF`（11 位）或 `18DAF110`（29 位）。 */
    private fun stripCanId(frame: String): String = when {
        frame.startsWith("18DA") && frame.length > 8 -> frame.substring(8)
        (frame.startsWith("7E") || frame.startsWith("7D")) && frame.length > 3 -> frame.substring(3)
        else -> frame
    }

    /**
     * 去掉单帧的长度字节（PCI）：`03 41 0D 32` 里的 `03` 表示后面还有 3 个字节。
     * 只在「首字节 == 剩余字节数」时删，避免误删真正的数据。
     */
    private fun stripLengthByte(frame: String): String {
        if (frame.length < 4) return frame
        val total = frame.length / 2
        val first = frame.substring(0, 2).toIntOrNull(16) ?: return frame
        return if (first == total - 1) frame.substring(2) else frame
    }

    /** 把响应拆成干净的数据帧：去掉提示符、分帧号、CAN 标识。 */
    fun frames(response: String): List<String> {
        val out = mutableListOf<String>()
        response.split("\r", "\n").forEach { raw ->
            var line = raw.trim().uppercase().replace(" ", "")
            if (line.isEmpty() || line == ">") return@forEach
            // 多帧序号 "0:" / "1:" / "2:"（含 "0:49" 无空格写法）
            val colon = line.indexOf(':')
            if (colon >= 0) line = line.substring(colon + 1)
            if (line.isEmpty() || !line.all { it.isDigit() || it in 'A'..'F' }) return@forEach
            if (line.length < 4) return@forEach
            out += line
        }
        return out
    }

    /**
     * 取某条服务/PID 的数据字节（十六进制，已去掉服务号与 PID）。
     * 兼容带头与不带头、单帧与多帧（多帧会自动拼接后续帧）。
     */
    fun dataFor(response: String, serviceHex: String, pidHex: String): String? {
        val want = (serviceHex + pidHex).uppercase()
        val parts = mutableListOf<String>()
        frames(response).forEach { frame ->
            val body = stripHeader(frame, want) ?: return@forEach
            parts += body
        }
        if (parts.isEmpty()) return null
        val joined = parts.joinToString("")
        return joined.ifEmpty { null }
    }

    /**
     * 去掉可能的 CAN 标识前缀，并校验帧内确实包含「服务号+PID」。
     * 返回「服务号+PID」之后的数据部分。
     */
    private fun stripHeader(frame: String, want: String): String? {
        // 依次尝试：无头 / 3 字符 11 位 ID / 8 字符 29 位 ID
        val candidates = listOf(0, 3, 8).mapNotNull { skip ->
            if (frame.length <= skip) null else frame.substring(skip)
        }
        candidates.forEach { rest ->
            // 直接以 服务+PID 开头
            if (rest.startsWith(want) && rest.length > want.length) return rest.substring(want.length)
            // 帧内带长度字节（如 03 41 0D 00）：找 want 出现的位置
            val idx = rest.indexOf(want)
            if (idx >= 0 && idx + want.length < rest.length && idx <= 2) {
                return rest.substring(idx + want.length)
            }
        }
        return null
    }

    /** 是否为负响应（7F 服务 错误码）。 */
    fun negative(response: String): String? {
        frames(response).forEach { frame ->
            listOf(0, 3, 8).forEach { skip ->
                val rest = if (frame.length > skip) frame.substring(skip) else return@forEach
                val idx = rest.indexOf("7F")
                if (idx >= 0 && rest.length >= idx + 6) {
                    val service = rest.substring(idx + 2, idx + 4)
                    val code = rest.substring(idx + 4, idx + 6)
                    return "服务 $service 被拒绝：${negativeText(code)}"
                }
            }
        }
        return null
    }

    fun negativeText(code: String): String = when (code.uppercase()) {
        "10" -> "通用拒绝"
        "11" -> "服务不支持"
        "12" -> "子功能/格式不支持"
        "21" -> "忙，稍后重试"
        "22" -> "条件不满足"
        "31" -> "请求超出范围"
        "33" -> "安全访问被拒"
        "78" -> "响应挂起（ECU 还在处理）"
        else -> "错误码 $code"
    }
}
