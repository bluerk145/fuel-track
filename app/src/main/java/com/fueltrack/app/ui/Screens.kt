package com.fueltrack.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.fueltrack.app.data.FillUp
import com.fueltrack.app.data.LiveTrip
import com.fueltrack.app.data.Stats
import com.fueltrack.app.data.TrackerStatus
import com.fueltrack.app.data.Trip
import com.fueltrack.app.data.TriggerMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun d(v: Double, n: Int = 1): String = "%.${n}f".format(v)
fun dOr(v: Double?, n: Int = 2, unit: String = ""): String =
    if (v == null) "—" else "%.${n}f".format(v) + unit

fun tsToText(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

private fun durationText(ms: Long): String {
    val min = ms / 60000
    val sec = (ms % 60000) / 1000
    return if (min >= 60) "${min / 60}h${min % 60}m" else "${min}m${sec}s"
}

// ---------------- Dashboard ----------------

@Composable
fun DashboardScreen(
    live: LiveTrip,
    status: TrackerStatus,
    stats: Stats,
    trips: List<Trip>,
    onRecordOnce: () -> Unit,
    onStopRecord: () -> Unit,
    onDeleteTrip: (Long) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("实时行程", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (status) {
                            TrackerStatus.STOPPED -> "等待蓝牙连接…"
                            TrackerStatus.WAITING -> "空闲"
                            TrackerStatus.RUNNING -> "记录中 · ${live.deviceName}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Metric("里程", d(live.distanceKm, 2) + " km")
                        Metric("当前速度", d(live.currentSpeedKmh, 0) + " km/h")
                        Metric("均速", d(live.avgSpeedKmh, 1) + " km/h")
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Metric("时长", if (live.running) durationText(System.currentTimeMillis() - live.startTimestamp) else "—")
                        Metric("转速", live.rpm?.toString() ?: "—")
                        Metric("油位", dOr(live.fuelLevelPct, 0, "%"))
                    }
                    if (live.note.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(live.note, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!live.running) {
                            Button(onClick = onRecordOnce) {
                                Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("手动记一次")
                            }
                        } else {
                            OutlinedButton(onClick = onStopRecord) { Text("结束本次") }
                        }
                    }
                }
            }
        }
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("累计统计", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Metric("总里程", d(stats.totalKm, 0) + " km")
                        Metric("总耗油", d(stats.totalLiters, 1) + " L")
                        Metric("GPS 里程", d(stats.gpsKm, 1) + " km")
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Metric("平均油耗", dOr(stats.lPer100Km, 2, " L/100km"))
                        Metric("每公里", dOr(stats.costPerKm, 2, " 元"))
                        Metric("总油费", d(stats.totalCost, 0) + " 元")
                    }
                }
            }
        }
        item {
            Text(
                "最近行程",
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
            )
        }
        if (trips.isEmpty()) {
            item {
                Text(
                    "还没有行程记录。连接车载蓝牙后会自动开始。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    modifier = Modifier.padding(4.dp)
                )
            }
        }
        items(trips.take(10)) { t ->
            Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${d(t.distanceKm, 2)} km · 均速 ${d(t.avgSpeedKmh, 1)}", fontWeight = FontWeight.Medium)
                        Text(
                            "${tsToText(t.startTimestamp)} · ${t.source} · ${t.deviceName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onDeleteTrip(t.id) }) {
                        Icon(Icons.Filled.Delete, "删除", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Metric(title: String, value: String) {
    Column {
        Text(title, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        Text(value, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
}

// ---------------- FillUps ----------------

@OptIn(ExperimentalTextApi::class)
@Composable
fun FillUpsScreen(
    fillUps: List<FillUp>,
    onAdd: (Double, Double, Double, String, String) -> Unit,
    onDelete: (Long) -> Unit,
    onExport: () -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { ConsumptionTrendCard(fillUps) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = onExport) {
                    Icon(Icons.Filled.Share, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导出 CSV")
                }
            }
        }
        item {
            Button(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("记一笔加油")
            }
        }
        if (fillUps.isEmpty()) {
            item {
                Text(
                    "还没有加油记录。记录两次以上就能算出油耗。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }
        }
        items(fillUps.sortedByDescending { it.timestamp }) { f ->
            Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${d(f.liters, 2)} L · ${d(f.totalCost, 2)} 元", fontWeight = FontWeight.Medium)
                        Text(
                            "${tsToText(f.timestamp)} · 表显 ${d(f.odometerKm, 0)} km · ${f.fuelType}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                        if (f.note.isNotBlank()) {
                            Text(f.note, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }
                    IconButton(onClick = { onDelete(f.id) }) {
                        Icon(Icons.Filled.Delete, "删除", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    if (showAdd) {
        AddFillUpDialog(onDismiss = { showAdd = false }, onConfirm = { o, l, p, ft, nt ->
            showAdd = false
            onAdd(o, l, p, ft, nt)
        })
    }
}

@Composable
private fun AddFillUpDialog(
    onDismiss: () -> Unit,
    onConfirm: (Double, Double, Double, String, String) -> Unit
) {
    var odo by remember { mutableStateOf("") }
    var liters by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var fuel by remember { mutableStateOf("92#") }
    var note by remember { mutableStateOf("") }
    val ok = odo.toDoubleOrNull() != null && liters.toDoubleOrNull() != null && price.toDoubleOrNull() != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增加油记录") },
        text = {
            Column {
                OutlinedTextField(
                    value = odo, onValueChange = { odo = it },
                    label = { Text("表显里程 (km)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = liters, onValueChange = { liters = it },
                    label = { Text("加油量 (L)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = price, onValueChange = { price = it },
                    label = { Text("单价 (元/L)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = fuel, onValueChange = { fuel = it },
                    label = { Text("油品") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    label = { Text("备注") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val total = (liters.toDoubleOrNull() ?: 0.0) * (price.toDoubleOrNull() ?: 0.0)
                if (total > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text("合计 ${d(total, 2)} 元", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ok,
                onClick = {
                    onConfirm(
                        odo.toDoubleOrNull() ?: 0.0,
                        liters.toDoubleOrNull() ?: 0.0,
                        price.toDoubleOrNull() ?: 0.0,
                        fuel,
                        note
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ---------------- 趋势图 ----------------

@OptIn(ExperimentalTextApi::class)
@Composable
private fun ConsumptionTrendCard(fillUps: List<FillUp>) {
    val sorted = fillUps.sortedBy { it.timestamp }
    val values = sorted.mapIndexedNotNull { i, f ->
        if (i == 0) null else {
            val prev = sorted[i - 1]
            val delta = f.odometerKm - prev.odometerKm
            if (delta > 0) f.liters / delta * 100 else null
        }
    }
    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("油耗趋势 (L/100km)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            if (values.size < 2) {
                Text(
                    "记录至少 2 次加油后显示趋势曲线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            } else {
                Text(
                    "平均 ${d(values.average())} · 最低 ${d(values.min())} · 最高 ${d(values.max())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
                Spacer(Modifier.height(10.dp))
                LineChart(values = values, modifier = Modifier.fillMaxWidth().height(150.dp))
            }
        }
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
private fun LineChart(values: List<Double>, modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = Color(0xFFE0E0E0)
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.sp, color = Color.Gray)
    val minV = values.min()
    val maxV = values.max()
    val spanRaw = maxV - minV
    val span = if (spanRaw > 0.01) spanRaw else 1.0
    val padV = span * 0.15
    val lo = minV - padV
    val hi = maxV + padV
    Canvas(modifier = modifier) {
        val left = 34.dp.toPx()
        val right = 8.dp.toPx()
        val top = 8.dp.toPx()
        val bottom = 20.dp.toPx()
        val chartW = size.width - left - right
        val chartH = size.height - top - bottom

        fun yFor(v: Double): Float =
            top + chartH * (1f - ((v - lo) / (hi - lo)).toFloat())

        fun xFor(i: Int): Float =
            if (values.size <= 1) left + chartW / 2 else left + chartW * i / (values.size - 1)

        for (g in 0..3) {
            val v = lo + (hi - lo) * g / 3
            val y = yFor(v)
            drawLine(gridColor, Offset(left, y), Offset(size.width - right, y), strokeWidth = 1f)
            drawText(
                textMeasurer = textMeasurer,
                text = d(v, 0),
                topLeft = Offset(0f, y - 7.dp.toPx()),
                style = labelStyle
            )
        }
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = xFor(i)
            val y = yFor(v)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, lineColor, style = Stroke(width = 2.5f.dp.toPx()))
        values.forEachIndexed { i, v ->
            drawCircle(lineColor, radius = 3.5f.dp.toPx(), center = Offset(xFor(i), yFor(v)))
        }
        val avgY = yFor(values.average())
        drawLine(
            lineColor.copy(alpha = 0.35f), Offset(left, avgY),
            Offset(size.width - right, avgY), strokeWidth = 1f.dp.toPx()
        )
        drawText(
            textMeasurer = textMeasurer,
            text = "${values.size} 次",
            topLeft = Offset(left, size.height - bottom + 3.dp.toPx()),
            style = labelStyle
        )
    }
}

// ---------------- Settings ----------------

@Composable
fun SettingsScreen(
    mode: TriggerMode,
    deviceAddress: String,
    obdAddress: String,
    paired: List<Pair<String, String>>,
    serviceOn: Boolean,
    minInterval: Int,
    minMove: Int,
    minAccuracy: Int,
    onModeChange: (TriggerMode) -> Unit,
    onDeviceChange: (String, String) -> Unit,
    onObdChange: (String, String) -> Unit,
    onServiceToggle: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onRefreshDevices: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("监控服务", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("前台服务常驻")
                        Text(
                            "开启后监听蓝牙，连接即开始记录行程。",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                    }
                    Switch(checked = serviceOn, onCheckedChange = onServiceToggle)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onRequestPermissions) { Text("检查/申请权限") }
            }
        }
        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("触发方式", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == TriggerMode.HANDSFREE, onClick = { onModeChange(TriggerMode.HANDSFREE) })
                    Text("车载免提蓝牙")
                    Spacer(Modifier.width(12.dp))
                    RadioButton(selected = mode == TriggerMode.OBD, onClick = { onModeChange(TriggerMode.OBD) })
                    Text("OBD-II (ELM327)")
                }
            }
        }
        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("目标设备", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = onRefreshDevices) { Text("刷新") }
                }
                Text(
                    "已配对设备（点选后立即生效）",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
                val current = if (mode == TriggerMode.OBD) obdAddress else deviceAddress
                if (paired.isEmpty()) {
                    Text("没有找到已配对设备，请先在系统蓝牙里配对。", color = Color.Gray)
                }
                paired.forEach { (addr, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = current.equals(addr, true),
                            onClick = {
                                if (mode == TriggerMode.OBD) onObdChange(addr, name)
                                else onDeviceChange(addr, name)
                            }
                        )
                        Column {
                            Text(name, fontWeight = FontWeight.Medium)
                            Text(addr, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }
                }
            }
        }
        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("GPS 参数", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                Text("采样间隔：${minInterval} 秒", style = MaterialTheme.typography.bodySmall)
                Text("最小位移：${minMove} 米（过滤怠速漂移）", style = MaterialTheme.typography.bodySmall)
                Text("精度阈值：${minAccuracy} 米", style = MaterialTheme.typography.bodySmall)
            }
        }
        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("关于", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "油耗记 v1.1 · 无广告、无账号、数据只存在本机。\n" +
                        "里程由 GPS 计算；OBD 模式额外读取车速/转速/油位。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}
