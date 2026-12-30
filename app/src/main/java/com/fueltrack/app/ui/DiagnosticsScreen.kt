package com.fueltrack.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fueltrack.app.bt.AdapterInfo
import com.fueltrack.app.bt.BatteryState
import com.fueltrack.app.bt.DiagCheck
import com.fueltrack.app.bt.DtcCode
import com.fueltrack.app.bt.DtcDescriptions
import com.fueltrack.app.bt.FreezeFrame
import com.fueltrack.app.bt.ReadinessStatus
import com.fueltrack.app.bt.VehicleInfo

@Composable
fun DiagnosticsScreen(vm: ObdViewModel) {
    val conn by vm.conn.collectAsState()
    val status by vm.status.collectAsState()
    val errorText by vm.error.collectAsState()
    val demo by vm.demo.collectAsState()
    val adapter by vm.adapterInfo.collectAsState()
    val supported by vm.supported.collectAsState()
    val stored by vm.stored.collectAsState()
    val pending by vm.pending.collectAsState()
    val permanent by vm.permanent.collectAsState()
    val readiness by vm.readiness.collectAsState()
    val vehicle by vm.vehicle.collectAsState()
    val freeze by vm.freeze.collectAsState()
    val battery by vm.battery.collectAsState()
    val checks by vm.checks.collectAsState()
    val diagRunning by vm.diagRunning.collectAsState()
    val responseNote by vm.responseNote.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ConnectionCard(
                conn = conn,
                status = status,
                demo = demo,
                adapter = adapter,
                supportedCount = supported.size,
                onDemoChange = { vm.setDemo(it) },
                onConnect = { vm.connect() },
                onDisconnect = { vm.disconnect() }
            )
        }
        responseNote?.let { note ->
            item { NoteBlock(note) }
        }
        errorText?.let { message ->
            item { ErrorBlock(message) }
        }
        item {
            DetectCard(
                connected = conn == ObdConnState.CONNECTED,
                running = diagRunning,
                checks = checks,
                onRun = { vm.runDiagnostics() }
            )
        }
        item {
            DtcCard(
                stored = stored,
                pending = pending,
                permanent = permanent,
                connected = conn == ObdConnState.CONNECTED,
                running = diagRunning,
                onClear = { vm.clearDtc() }
            )
        }
        item { ReadinessCard(readiness) }
        item { VehicleCard(vehicle, supported.size) }
        item { FreezeFrameCard(freeze) }
        item { BatteryCard(battery) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ConnectionCard(
    conn: ObdConnState,
    status: String,
    demo: Boolean,
    adapter: AdapterInfo,
    supportedCount: Int,
    onDemoChange: (Boolean) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    DiagCard(title = "OBD 诊断") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(connColor(conn), CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("演示模式")
                Text(
                    "无 OBD 硬件时使用内置数据（含示例故障码 P0171）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = demo, onCheckedChange = onDemoChange)
        }
        if (adapter.version != null || adapter.protocolName != null) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))
            // v2.7：ATI 正常应回 "ELM327 v1.5"。若回的是 CAN ERROR / STOPPED 之类，
            // 说明这是总线报错被误当成了型号，直接标明。
            val adapterLabel = adapter.version?.let { v ->
                if (v.contains("ELM", true) || v.contains("OBD", true)) v else "异常应答：$v"
            }
            InfoLine("适配器", adapterLabel ?: "—")
            InfoLine("当前协议", adapter.protocolName ?: "—")
            InfoLine("支持 PID", "$supportedCount 个")
            if (adapter.version != null) {
                InfoLine("车辆 ECU", if (adapter.ecuResponding) "有响应" else "无响应 ⚠")
            }
            if (adapter.version != null && !adapter.ecuResponding) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "适配器能回 AT 命令，但车辆没回应 0100。请确认：① 点火开关在 ON（仪表全亮）；" +
                        "② OBD 插头插到底；③ 若仍不行，说明该车可能不走标准 OBD-II 协议。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        when (conn) {
            ObdConnState.CONNECTED -> OutlinedButton(
                onClick = onDisconnect,
                modifier = Modifier.fillMaxWidth()
            ) { Text("断开连接") }

            ObdConnState.CONNECTING -> Button(
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth()
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("连接中…")
            }

            ObdConnState.DISCONNECTED -> Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth()
            ) { Text("连接 OBD") }
        }
    }
}

@Composable
private fun DetectCard(
    connected: Boolean,
    running: Boolean,
    checks: List<DiagCheck>,
    onRun: () -> Unit
) {
    DiagCard(title = "一键检测") {
        Button(
            onClick = onRun,
            enabled = connected && !running,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (running) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("检测中…")
            } else {
                Text("开始检测")
            }
        }
        if (checks.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "连接后点击开始，逐项给出电瓶、故障灯、故障码、就绪状态、VIN 与 PID 结论。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            checks.forEach { CheckRow(it) }
        }
    }
}

@Composable
private fun CheckRow(check: DiagCheck) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (check.ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            null,
            tint = if (check.ok) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(check.label, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Text(
            check.value,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DtcCard(
    stored: List<DtcCode>,
    pending: List<DtcCode>,
    permanent: List<DtcCode>,
    connected: Boolean,
    running: Boolean,
    onClear: () -> Unit
) {
    val total = stored.size + pending.size + permanent.size
    DiagCard(title = "故障码") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "共 $total 个",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClear, enabled = connected && !running) {
                Text("清除故障码")
            }
        }
        if (total == 0) {
            Text(
                "没有读取到故障码。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            DtcGroup(stored, "存储码（已确认，车会点亮故障灯）")
            DtcGroup(pending, "待定码（出现过一次，尚未确认）")
            DtcGroup(permanent, "永久码（需故障自行消失后才能清）")
        }
        if (connected) {
            Spacer(Modifier.height(6.dp))
            Text(
                "清除会同时关闭故障灯并重置就绪状态，请确认故障已排除。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DtcGroup(list: List<DtcCode>, label: String) {
    if (list.isEmpty()) return
    Text(
        label,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
    list.forEach { code ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(58.dp)
                    .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    code.code,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    code.description,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    DtcDescriptions.systemLabel(code.code) + " · " + DtcDescriptions.groupLabel(code.code),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ReadinessCard(readiness: ReadinessStatus?) {
    DiagCard(title = "就绪状态") {
        if (readiness == null) {
            Text(
                "未读取或车辆不支持。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (readiness.milOn) Icons.Filled.Warning else Icons.Filled.CheckCircle,
                    null,
                    tint = if (readiness.milOn) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (readiness.milOn) "故障灯点亮" else "故障灯熄灭",
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${readiness.dtcCount} 个故障码",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            val supported = readiness.items.filter { it.supported }
            supported.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (item.complete) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                        null,
                        tint = if (item.complete) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(item.name, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(
                        if (item.complete) "完成" else "未完成",
                        fontSize = 12.sp,
                        color = if (item.complete) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
            }
            if (supported.isEmpty()) {
                Text(
                    "车辆未报告支持的就绪监测项。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun VehicleCard(vehicle: VehicleInfo?, supportedCount: Int) {
    DiagCard(title = "车辆信息") {
        if (vehicle == null) {
            Text(
                "未读取。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            InfoLine("VIN", vehicle.vin ?: "未读取")
            InfoLine("校准 ID", vehicle.calibrationId ?: "未读取")
            InfoLine("CVN", vehicle.cvn ?: "未读取")
            InfoLine("OBD 标准", vehicle.obdStandard ?: "未读取")
            InfoLine(
                "支持 PID",
                if (vehicle.supportedPidCount > 0) "${vehicle.supportedPidCount} 个" else "未读取"
            )
            if (vehicle.supportedPidCount == 0 && supportedCount > 0) {
                InfoLine("探测结果", "$supportedCount 个")
            }
        }
    }
}

@Composable
private fun FreezeFrameCard(freeze: FreezeFrame?) {
    DiagCard(title = "冻结帧") {
        if (freeze == null || (freeze.rpm == null && freeze.speedKmh == null &&
                freeze.coolantC == null && freeze.loadPct == null)
        ) {
            Text(
                "未读取到冻结帧。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            InfoLine("关联故障码", freeze?.dtc ?: "未读取")
            InfoLine("转速", freeze?.rpm?.let { "$it rpm" } ?: "—")
            InfoLine("车速", freeze?.speedKmh?.let { "$it km/h" } ?: "—")
            InfoLine("水温", freeze?.coolantC?.let { "$it °C" } ?: "—")
            InfoLine("负荷", freeze?.loadPct?.let { "%.1f %%".format(it) } ?: "—")
        }
    }
}

@Composable
private fun BatteryCard(battery: BatteryState) {
    DiagCard(title = "电瓶与充电") {
        InfoLine("当前电压", battery.current?.let { "%.2f V".format(it) } ?: "未读取")
        InfoLine("最低电压", battery.min?.let { "%.2f V".format(it) } ?: "—")
        InfoLine("最高电压", battery.max?.let { "%.2f V".format(it) } ?: "—")
        val low = battery.current != null && battery.current < 11.8
        if (low) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Text(
                    "电压偏低，请检查电瓶或充电系统。",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun DiagCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(84.dp)
        )
        Text(value, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ErrorBlock(text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Warning,
                null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontSize = 12.sp
            )
        }
    }
}

private fun connColor(conn: ObdConnState): Color = when (conn) {
    ObdConnState.CONNECTED -> Color(0xFF2E7D32)
    ObdConnState.CONNECTING -> Color(0xFFF9A825)
    ObdConnState.DISCONNECTED -> Color(0xFF9E9E9E)
}

/** ECU 负响应提示：说明「车辆不支持/条件不满足」，与「没读到」区分开。 */
@Composable
private fun NoteBlock(text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Warning,
                null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                fontSize = 12.sp
            )
        }
    }
}
