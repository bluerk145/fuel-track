package com.fueltrack.app.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fueltrack.app.bt.BatteryState
import com.fueltrack.app.bt.PidSpec
import com.fueltrack.app.bt.Pids

@Composable
fun LiveDataScreen(vm: ObdViewModel) {
    val ctx = LocalContext.current
    val conn by vm.conn.collectAsState()
    val status by vm.status.collectAsState()
    val errorText by vm.error.collectAsState()
    val demo by vm.demo.collectAsState()
    val supported by vm.supported.collectAsState()
    val selected by vm.selected.collectAsState()
    val live by vm.live.collectAsState()
    val trends by vm.trends.collectAsState()
    val recording by vm.recording.collectAsState()
    val recordCount by vm.recordCount.collectAsState()
    val battery by vm.battery.collectAsState()

    var trendPid by remember { mutableStateOf(0) }
    val rawNotes by vm.rawNotes.collectAsState()
    LaunchedEffect(selected) {
        if (!selected.contains(trendPid)) {
            trendPid = selected.firstOrNull() ?: Pids.ALL.first().pid
        }
    }
    val orderedSelected = Pids.ALL.filter { selected.contains(it.pid) }
    val connected = conn == ObdConnState.CONNECTED

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LiveHeader(
                conn = conn,
                status = status,
                demo = demo,
                onConnect = { vm.connect() },
                onDisconnect = { vm.disconnect() }
            )
        }
        errorText?.let { message ->
            item { LiveError(message) }
        }
        item {
            PidSelectCard(
                supported = supported,
                selected = selected,
                live = live,
                rawNotes = rawNotes,
                connected = connected,
                onToggle = { vm.togglePid(it) }
            )
        }
        if (orderedSelected.isEmpty()) {
            item {
                Text(
                    "至少勾选一个参数。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(orderedSelected) { spec ->
            GaugeCard(
                spec = spec,
                value = live[spec.pid],
                selected = spec.pid == trendPid,
                onClick = { trendPid = spec.pid }
            )
        }
        item {
            TrendCard(
                spec = Pids.byPid(trendPid),
                values = trends[trendPid] ?: emptyList(),
                battery = battery
            )
        }
        item {
            RecordCard(
                recording = recording,
                count = recordCount,
                connected = connected,
                onToggle = { vm.setRecording(it) },
                onExport = {
                    vm.exportLiveCsv { uri ->
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        ctx.startActivity(Intent.createChooser(send, "导出实时数据"))
                    }
                },
                onClear = { vm.clearRecords() }
            )
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun LiveHeader(
    conn: ObdConnState,
    status: String,
    demo: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    LiveCard(title = "实时数据") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(liveDotColor(conn), CircleShape))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(status, style = MaterialTheme.typography.bodyMedium)
                if (demo) {
                    Text(
                        "演示模式 · 数据为内置模拟值",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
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
private fun PidSelectCard(
    supported: Set<Int>,
    selected: Set<Int>,
    live: Map<Int, Double>,
    rawNotes: Map<Int, String>,
    connected: Boolean,
    onToggle: (Int) -> Unit
) {
    LiveCard(title = "参数选择") {
        Text(
            "每项下方是车辆这次的真实回应：数值=读到了；「未声明」=位图里没列；" +
                "其余（NO DATA / 超时 / 7F…）=车辆没给数据，点一下可展开原始应答。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Pids.ALL.chunked(2).forEach { rowSpecs ->
            Row(Modifier.fillMaxWidth()) {
                rowSpecs.forEach { spec ->
                    // v2.6：不因「位图没声明」就禁止勾选，很多车位图不准。
                    val declared = supported.isEmpty() || supported.contains(spec.pid)
                    var expanded by remember { mutableStateOf(false) }
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = connected) { onToggle(spec.pid) }
                            .padding(vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = selected.contains(spec.pid),
                                onCheckedChange = { onToggle(spec.pid) },
                                enabled = connected
                            )
                            Text(
                                spec.label,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val valueText = live[spec.pid]?.let { "%.${spec.decimals}f".format(it) }
                        val raw = rawNotes[spec.pid]
                        val statusText = when {
                            valueText != null -> valueText
                            !declared -> "未声明"
                            else -> "—"
                        }
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (valueText != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (raw != null && raw.isNotBlank()) {
                            Text(
                                if (expanded) raw else raw.take(18) + if (raw.length > 18) "…" else "",
                                fontSize = 10.sp,
                                maxLines = if (expanded) 4 else 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.clickable { expanded = !expanded }
                            )
                        }
                    }
                }
                if (rowSpecs.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
@Composable

private fun GaugeCard(
    spec: PidSpec,
    value: Double?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val fraction = value
        ?.let { ((it - spec.min) / (spec.max - spec.min)).coerceIn(0.0, 1.0).toFloat() }
        ?: 0f
    val container = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    spec.label,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (selected) {
                    Text(
                        "趋势中",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    value?.let { "%.${spec.decimals}f".format(it) } ?: "—",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    spec.unit,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(8.dp)
            )
        }
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
private fun TrendCard(spec: PidSpec?, values: List<Double>, battery: BatteryState) {
    LiveCard(title = "趋势 · ${spec?.label ?: "—"}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "最近 ${values.size} 个采样点",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                values.lastOrNull()
                    ?.let { "%.${spec?.decimals ?: 1}f".format(it) + " ${spec?.unit ?: ""}" }
                    ?: "—",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }
        Spacer(Modifier.height(6.dp))
        if (values.isEmpty()) {
            Text(
                "连接并开始轮询后显示曲线。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LiveChart(
                values = values,
                decimals = spec?.decimals ?: 1,
                modifier = Modifier.fillMaxWidth().height(140.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniStat("当前电压", battery.current?.let { "%.2f V".format(it) } ?: "—", Modifier.weight(1f))
            MiniStat("最低电压", battery.min?.let { "%.2f V".format(it) } ?: "—", Modifier.weight(1f))
            MiniStat("最高电压", battery.max?.let { "%.2f V".format(it) } ?: "—", Modifier.weight(1f))
        }
        if (battery.current != null && battery.current < 11.8) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "电压偏低，请检查电瓶或充电系统。",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
private fun LiveChart(values: List<Double>, decimals: Int, modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(
        fontSize = 10.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val minV = values.minOrNull() ?: 0.0
    val maxV = values.maxOrNull() ?: 0.0
    val span = (maxV - minV).takeIf { it > 1e-6 } ?: 1.0
    val lo = minV - span * 0.15
    val hi = maxV + span * 0.15
    Canvas(modifier) {
        val left = 8.dp.toPx()
        val right = 8.dp.toPx()
        val top = 14.dp.toPx()
        val bottom = 10.dp.toPx()
        val chartW = size.width - left - right
        val chartH = size.height - top - bottom

        fun yFor(v: Double): Float =
            top + chartH * (1f - ((v - lo) / (hi - lo)).toFloat())

        fun xFor(i: Int): Float =
            if (values.size <= 1) left + chartW / 2 else left + chartW * i / (values.size - 1)

        for (g in 0..2) {
            val v = lo + (hi - lo) * g / 2
            val y = yFor(v)
            drawLine(gridColor, Offset(left, y), Offset(size.width - right, y), strokeWidth = 1f)
        }
        val linePath = Path()
        values.forEachIndexed { i, v ->
            val x = xFor(i)
            val y = yFor(v)
            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }
        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(xFor(values.lastIndex), size.height - bottom)
            lineTo(xFor(0), size.height - bottom)
            close()
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.30f), lineColor.copy(alpha = 0.02f)),
                startY = top,
                endY = size.height - bottom
            )
        )
        drawPath(linePath, lineColor, style = Stroke(width = 2.2.dp.toPx()))
        val last = values.lastIndex
        val lastCenter = Offset(xFor(last), yFor(values[last]))
        drawCircle(Color.White, radius = 4.dp.toPx(), center = lastCenter)
        drawCircle(lineColor, radius = 4.dp.toPx(), center = lastCenter, style = Stroke(2.dp.toPx()))
        drawText(
            textMeasurer = measurer,
            text = "%.${decimals}f".format(values.last()),
            topLeft = Offset(left, 0f),
            style = labelStyle
        )
    }
}

@Composable
private fun RecordCard(
    recording: Boolean,
    count: Int,
    connected: Boolean,
    onToggle: (Boolean) -> Unit,
    onExport: () -> Unit,
    onClear: () -> Unit
) {
    LiveCard(title = "实时数据记录") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("记录勾选参数")
                Text(
                    "每 0.6 秒一个采样点，可导出带 UTF-8 BOM 的 CSV。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = recording, onCheckedChange = onToggle, enabled = connected)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onExport,
                enabled = count > 0,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Share, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("导出 CSV")
            }
            OutlinedButton(
                onClick = onClear,
                enabled = count > 0,
                modifier = Modifier.weight(1f)
            ) { Text("清空记录") }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "已记录 $count 条",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MiniStat(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(8.dp)
    ) {
        Text(
            title,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LiveError(text: String) {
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

@Composable
private fun LiveCard(title: String, content: @Composable () -> Unit) {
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

private fun liveDotColor(conn: ObdConnState): Color = when (conn) {
    ObdConnState.CONNECTED -> Color(0xFF2E7D32)
    ObdConnState.CONNECTING -> Color(0xFFF9A825)
    ObdConnState.DISCONNECTED -> Color(0xFF9E9E9E)
}
