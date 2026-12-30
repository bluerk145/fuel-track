package com.fueltrack.app.ui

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fueltrack.app.data.FillUp
import com.fueltrack.app.data.LiveTrip
import com.fueltrack.app.data.Stats
import com.fueltrack.app.data.TrackerStatus
import com.fueltrack.app.data.Trip
import com.fueltrack.app.data.RouteCodec
import com.fueltrack.app.data.TrackPoint
import com.fueltrack.app.data.TriggerMode
import com.fueltrack.app.track.combined
import com.fueltrack.app.data.BandStat
import com.fueltrack.app.data.FuelSource
import com.fueltrack.app.data.FillSource
import com.fueltrack.app.bt.BleScan
import com.fueltrack.app.util.AuditFix
import com.fueltrack.app.util.AuditItem
import com.fueltrack.app.util.AuditReport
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

private fun sourceLabel(source: String): String = when (source) {
    TriggerMode.HANDSFREE.name -> "车载免提"
    TriggerMode.OBD.name -> "OBD"
    else -> source
}
@OptIn(ExperimentalTextApi::class)
@Composable
fun DashboardScreen(
    live: LiveTrip,
    status: TrackerStatus,
    lastError: String?,
    stats: Stats,
    trips: List<Trip>,
    bands: List<BandStat>,
    liveBands: List<BandStat>,
    fuelSource: FuelSource,
    onRecordOnce: () -> Unit,
    onStopRecord: () -> Unit,
    onDeleteTrip: (Long) -> Unit,
    onClearBands: () -> Unit
) {
    var detail by remember { mutableStateOf<Trip?>(null) }
    val totalMinutes = trips.sumOf { ((it.endTimestamp - it.startTimestamp) / 60000L).coerceAtLeast(0L) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LiveGaugeCard(
                live = live,
                status = status,
                lastError = lastError,
                onRecordOnce = onRecordOnce,
                onStopRecord = onStopRecord
            )
        }
        item {
            StatsCard(
                stats = stats,
                tripCount = stats.tripCount,
                fillCount = stats.fillCount,
                totalMinutes = totalMinutes
            )
        }
        item { BandFuelCard(bands = bands, liveBands = liveBands, source = fuelSource, onClear = onClearBands) }
        item { SectionTitle("行程记录（${trips.size} 条，全部显示）") }
        if (trips.isEmpty()) {
            item { EmptyHint("还没有行程记录。连接车载蓝牙后会自动开始。") }
        }
        items(trips) { trip ->
            TripRow(
                trip = trip,
                onOpen = { detail = trip },
                onDelete = { onDeleteTrip(trip.id) }
            )
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    detail?.let { target ->
        TripDetailDialog(
            trip = target,
            onDismiss = { detail = null },
            onDelete = {
                onDeleteTrip(target.id)
                detail = null
            }
        )
    }
}

@Composable
private fun LiveGaugeCard(
    live: LiveTrip,
    status: TrackerStatus,
    lastError: String?,
    onRecordOnce: () -> Unit,
    onStopRecord: () -> Unit
) {
    val gradient = Brush.linearGradient(
        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)
    )
    val onColor = MaterialTheme.colorScheme.onPrimary
    Card(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().background(gradient).padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "实时行程",
                    color = onColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(statusText(status))
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    d(live.distanceKm, 2),
                    color = onColor,
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "km",
                    color = onColor.copy(alpha = 0.85f),
                    fontSize = 15.sp,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GaugeMetric("当前速度", "${d(live.currentSpeedKmh, 0)} km/h", Modifier.weight(1f))
                GaugeMetric("均速", "${d(live.avgSpeedKmh, 1)} km/h", Modifier.weight(1f))
                GaugeMetric(
                    "时长",
                    if (live.running) durationText(System.currentTimeMillis() - live.startTimestamp) else "—",
                    Modifier.weight(1f)
                )
            }
            if (live.source == TriggerMode.OBD.name) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GaugeMetric("转速", live.rpm?.toString() ?: "—", Modifier.weight(1f))
                    GaugeMetric("油位", dOr(live.fuelLevelPct, 0, "%"), Modifier.weight(1f))
                    GaugeMetric("估算油耗", dOr(live.estimatedLPer100Km, 1, " L/100km"), Modifier.weight(1f))
                }
            }
            if (live.note.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(live.note, color = onColor.copy(alpha = 0.82f), fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
            if (!live.running) {
                PillButton(text = "手动记一次", icon = true, onClick = onRecordOnce)
            } else {
                PillButton(text = "结束本次", icon = false, onClick = onStopRecord)
            }
            if (!lastError.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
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
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            lastError,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String) {
    val onColor = MaterialTheme.colorScheme.onPrimary
    Surface(shape = CircleShape, color = onColor.copy(alpha = 0.20f)) {
        Text(
            text,
            color = onColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun PillButton(text: String, icon: Boolean, onClick: () -> Unit) {
    val onColor = MaterialTheme.colorScheme.onPrimary
    Surface(shape = CircleShape, color = onColor.copy(alpha = 0.20f)) {
        Row(
            Modifier.clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon) {
                Icon(Icons.Filled.Add, null, tint = onColor, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, color = onColor, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun GaugeMetric(title: String, value: String, modifier: Modifier = Modifier) {
    val onColor = MaterialTheme.colorScheme.onPrimary
    Column(modifier) {
        Text(title, color = onColor.copy(alpha = 0.78f), fontSize = 11.sp)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            color = onColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun statusText(status: TrackerStatus): String = when (status) {
    TrackerStatus.STOPPED -> "等待连接"
    TrackerStatus.WAITING -> "空闲"
    TrackerStatus.RUNNING -> "记录中"
}

@Composable
private fun StatsCard(stats: Stats, tripCount: Int, fillCount: Int, totalMinutes: Long) {
    Card(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("累计统计", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(
                "全部数据按实际数值显示，不四舍五入成整数、不省略",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBlock("总里程", d(stats.totalKm, 2) + " km", Modifier.weight(1f))
                StatBlock("总耗油", d(stats.totalLiters, 2) + " L", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBlock("平均油耗", dOr(stats.lPer100Km, 2, " L/100km"), Modifier.weight(1f))
                StatBlock("每公里油费", dOr(stats.costPerKm, 3, " 元/km"), Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBlock("总油费", d(stats.totalCost, 2) + " 元", Modifier.weight(1f))
                StatBlock("GPS 里程", d(stats.gpsKm, 2) + " km", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBlock("加油次数", "$fillCount 次", Modifier.weight(1f))
                StatBlock("行程次数", "$tripCount 次", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBlock("累计行驶", "$totalMinutes 分钟", Modifier.weight(1f))
                StatBlock("百公里油费", dOr(stats.costPerKm?.let { it * 100.0 }, 2, " 元"), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatBlock(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp)
    ) {
        Text(title, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(3.dp))
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            softWrap = true
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
    )
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun TripRow(trip: Trip, onOpen: () -> Unit, onDelete: () -> Unit) {
    val routeKm = RouteCodec.totalKm(trip.route)
    Card(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().clickable { onOpen() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(42.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Home,
                        null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${d(trip.distanceKm, 3)} km · 均速 ${d(trip.avgSpeedKmh, 1)} km/h",
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "${tsToText(trip.startTimestamp)} → ${tsToText(trip.endTimestamp)} · " +
                            "${sourceLabel(trip.source)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        if (trip.route.size >= 2) {
                            "路线 ${d(routeKm, 3)} km · ${trip.route.size} 个轨迹点"
                        } else {
                            "无轨迹点（未拿到 GPS 定位）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val fuelText = buildList {
                        trip.estimatedFuelLiters?.let { add("耗油 ${d(it, 2)} L") }
                        trip.estimatedLPer100Km?.let { add("油耗 ${d(it, 2)} L/100km") }
                        if (trip.startFuelLevelPct != null) {
                            add("油位 ${d(trip.startFuelLevelPct, 1)}% → ${dOr(trip.endFuelLevelPct, 1, "%")}")
                        }
                    }
                    if (fuelText.isNotEmpty()) {
                        Text(
                            fuelText.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        "删除",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (trip.route.size >= 2) {
                Spacer(Modifier.height(10.dp))
                RouteCanvas(trip.route, Modifier.fillMaxWidth().height(96.dp))
            }
        }
    }
}

/** 行程详情：距离、时长、速度、油耗、油位 + 路线图。 */
@Composable
private fun TripDetailDialog(trip: Trip, onDismiss: () -> Unit, onDelete: () -> Unit) {
    val routeKm = RouteCodec.totalKm(trip.route)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("行程详情") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DetailLine("开始", tsToText(trip.startTimestamp))
                DetailLine("结束", tsToText(trip.endTimestamp))
                DetailLine("时长", durationText(trip.endTimestamp - trip.startTimestamp))
                DetailLine("行程距离", "${d(trip.distanceKm, 3)} km")
                DetailLine(
                    "路线",
                    if (trip.route.size >= 2) {
                        "${d(routeKm, 3)} km · ${trip.route.size} 个轨迹点"
                    } else {
                        "无轨迹点"
                    }
                )
                DetailLine("平均速度", "${d(trip.avgSpeedKmh, 1)} km/h")
                DetailLine("触发方式", sourceLabel(trip.source))
                DetailLine("设备", trip.deviceName.ifBlank { "—" })
                trip.startFuelLevelPct?.let {
                    DetailLine("油位", "${d(it, 1)}% → ${dOr(trip.endFuelLevelPct, 1, "%")}")
                }
                trip.estimatedFuelLiters?.let { DetailLine("估算耗油", d(it, 2) + " L") }
                trip.estimatedLPer100Km?.let { DetailLine("估算油耗", d(it, 2) + " L/100km") }
                if (trip.route.size >= 2) {
                    Spacer(Modifier.height(10.dp))
                    RouteCanvas(trip.route, Modifier.fillMaxWidth().height(200.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "圆点＝起点，方点＝终点（按经纬度等比缩放的路线示意）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = { TextButton(onClick = onDelete) { Text("删除这条") } }
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(78.dp)
        )
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** 路线示意：把经纬度等比缩放到画布里画折线 + 起终点标记。 */
@Composable
private fun RouteCanvas(points: List<TrackPoint>, modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val startColor = MaterialTheme.colorScheme.tertiary
    val bg = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        drawRoundRect(color = bg, cornerRadius = CornerRadius(14f, 14f))
        if (points.size < 2) return@Canvas
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLng = points.minOf { it.lng }
        val maxLng = points.maxOf { it.lng }
        val spanLat = (maxLat - minLat).coerceAtLeast(1e-6)
        val spanLng = (maxLng - minLng).coerceAtLeast(1e-6)
        val pad = 14f
        val w = (size.width - pad * 2).coerceAtLeast(1f)
        val h = (size.height - pad * 2).coerceAtLeast(1f)
        fun px(lng: Double) = pad + ((lng - minLng) / spanLng * w).toFloat()
        fun py(lat: Double) = pad + h - ((lat - minLat) / spanLat * h).toFloat()
        val path = Path()
        points.forEachIndexed { index, point ->
            val x = px(point.lng)
            val y = py(point.lat)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = lineColor, style = Stroke(width = 4f))
        val first = points.first()
        val last = points.last()
        drawCircle(startColor, radius = 7f, center = Offset(px(first.lng), py(first.lat)))
        drawRect(
            color = lineColor,
            topLeft = Offset(px(last.lng) - 6f, py(last.lat) - 6f),
            size = Size(12f, 12f)
        )
    }
}

// ---------------- 加油页 ----------------

@OptIn(ExperimentalTextApi::class)
@Composable
fun FillUpsScreen(
    fillUps: List<FillUp>,
    onAdd: (Double, Double, Double, String, String) -> Unit,
    onUpdate: (Long, Double, Double, Double, String, String) -> Unit,
    onDelete: (Long) -> Unit,
    onExport: () -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FillUp?>(null) }
    var deleting by remember { mutableStateOf<FillUp?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { ConsumptionTrendCard(fillUps) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Share, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导出 CSV")
                }
                Button(onClick = { showAdd = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("记一笔加油")
                }
            }
        }
        if (fillUps.isEmpty()) {
            item { EmptyHint("还没有加油记录。手动记一笔，或用 OBD 模式跑一段路后自动识别加油。") }
        }
        items(fillUps.sortedByDescending { it.timestamp }) { fillUp ->
            FillUpRow(
                fillUp = fillUp,
                onEdit = { editing = fillUp },
                onDelete = { deleting = fillUp }
            )
        }
        item { Spacer(Modifier.height(8.dp)) }
    }

    if (showAdd) {
        AddFillUpDialog(
            onDismiss = { showAdd = false },
            onConfirm = { o, l, p, ft, nt ->
                showAdd = false
                onAdd(o, l, p, ft, nt)
            }
        )
    }

    editing?.let { target ->
        EditFillUpDialog(
            fillUp = target,
            onDismiss = { editing = null },
            onConfirm = { liters, price, fuel, note ->
                editing = null
                onUpdate(target.id, target.odometerKm, liters, price, fuel, note)
            }
        )
    }

    // v2.0：删除逐条确认，每次只删选中的这一条
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除这条加油记录？") },
            text = {
                Text(
                    "${tsToText(target.timestamp)} · ${d(target.liters, 2)} L · " +
                        "${target.source.label}\n只删除这一条，其他记录不受影响。",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    onDelete(target.id)
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun FillUpRow(fillUp: FillUp, onEdit: () -> Unit, onDelete: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (fillUp.source == FillSource.OBD) "OBD" else "+",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${d(fillUp.liters, 2)} L · " +
                        if (fillUp.hasPrice) "${d(fillUp.totalCost, 2)} 元" else "待填单价",
                    fontWeight = FontWeight.Medium
                )
                val odoText =
                    if (fillUp.odometerKm > 0.0) "表显 ${d(fillUp.odometerKm, 0)} km · " else ""
                Text(
                    "${tsToText(fillUp.timestamp)} · " + odoText +
                        "${fillUp.fuelType} · ${fillUp.source.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                fillUp.levelPct?.let { level ->
                    Text(
                        "油位 ${d(level, 1)}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (fillUp.note.isNotBlank()) {
                    Text(
                        fillUp.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(onClick = onEdit) { Text("编辑", fontSize = 12.sp) }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    "删除",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** v2.0：补填单价/修正升数（OBD 识别的记录尤其需要）。 */
@Composable
private fun EditFillUpDialog(
    fillUp: FillUp,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double, String, String) -> Unit
) {
    var liters by remember { mutableStateOf("%.2f".format(fillUp.liters)) }
    var price by remember {
        mutableStateOf(if (fillUp.hasPrice) "%.2f".format(fillUp.pricePerLiter) else "")
    }
    var fuel by remember { mutableStateOf(fillUp.fuelType) }
    var note by remember { mutableStateOf(fillUp.note) }
    val ok = liters.toDoubleOrNull() != null && price.toDoubleOrNull() != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改加油记录") },
        text = {
            Column {
                Text(
                    "${tsToText(fillUp.timestamp)} · ${fillUp.source.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = liters,
                    onValueChange = { liters = it },
                    label = { Text("加油量 (L)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text("单价 (元/L)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = fuel,
                    onValueChange = { fuel = it },
                    label = { Text("油品") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注") },
                    singleLine = true,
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
    val ok = odo.toDoubleOrNull() != null &&
        liters.toDoubleOrNull() != null &&
        price.toDoubleOrNull() != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增加油记录") },
        text = {
            Column {
                OutlinedTextField(
                    value = odo,
                    onValueChange = { odo = it },
                    label = { Text("表显里程 (km)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = liters,
                    onValueChange = { liters = it },
                    label = { Text("加油量 (L)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text("单价 (元/L)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = fuel,
                    onValueChange = { fuel = it },
                    label = { Text("油品") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注") },
                    singleLine = true,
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
        if (i == 0) {
            null
        } else {
            val prev = sorted[i - 1]
            val delta = f.odometerKm - prev.odometerKm
            if (delta > 0) f.liters / delta * 100 else null
        }
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "油耗趋势",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "L/100km",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            if (values.size < 2) {
                Text(
                    "记录至少 2 次加油后显示趋势曲线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatBlock("平均", d(values.average(), 2), Modifier.weight(1f))
                    StatBlock("最低", d(values.minOrNull() ?: 0.0, 2), Modifier.weight(1f))
                    StatBlock("最高", d(values.maxOrNull() ?: 0.0, 2), Modifier.weight(1f))
                }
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
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val labelStyle = TextStyle(fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    val minV = values.minOrNull() ?: 0.0
    val maxV = values.maxOrNull() ?: 0.0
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
                colors = listOf(lineColor.copy(alpha = 0.32f), lineColor.copy(alpha = 0.02f)),
                startY = top,
                endY = size.height - bottom
            )
        )
        drawPath(linePath, lineColor, style = Stroke(width = 2.5.dp.toPx()))
        values.forEachIndexed { i, v ->
            val center = Offset(xFor(i), yFor(v))
            drawCircle(Color.White, radius = 4.dp.toPx(), center = center)
            drawCircle(lineColor, radius = 4.dp.toPx(), center = center, style = Stroke(2.dp.toPx()))
        }
        val avgY = yFor(values.average())
        drawLine(
            lineColor.copy(alpha = 0.35f),
            Offset(left, avgY),
            Offset(size.width - right, avgY),
            strokeWidth = 1.dp.toPx()
        )
        drawText(
            textMeasurer = textMeasurer,
            text = "${values.size} 次",
            topLeft = Offset(left, size.height - bottom + 3.dp.toPx()),
            style = labelStyle
        )
    }
}

// ---------------- 设置页 ----------------

@Composable
fun SettingsScreen(
    mode: TriggerMode,
    deviceAddress: String,
    obdAddress: String,
    paired: List<Pair<String, String>>,
    serviceOn: Boolean,
    rootAssist: Boolean,
    rootBusy: Boolean,
    rootStatus: String,
    tankCapacity: Double,
    minInterval: Int,
    minMove: Int,
    minAccuracy: Int,
    audit: AuditReport,
    auditBusy: Boolean,
    bootAutoStart: Boolean,
    btOnly: Boolean,
    onModeChange: (TriggerMode) -> Unit,
    onDeviceChange: (String, String) -> Unit,
    onObdChange: (String, String) -> Unit,
    onServiceToggle: (Boolean) -> Unit,
    onRootToggle: (Boolean) -> Unit,
    onTankCapacityChange: (Double) -> Unit,
    onRequestPermissions: () -> Unit,
    onRefreshDevices: () -> Unit,
    onRunAudit: () -> Unit,
    onRootFix: () -> Unit,
    onFixItem: (AuditItem) -> Unit,
    onBootAutoStartChange: (Boolean) -> Unit,
    onBtOnlyChange: (Boolean) -> Unit,
    bleDevices: List<BleScan.Item>,
    bleScanBusy: Boolean,
    onScanBle: () -> Unit,
    onSelectBle: (String, String) -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionCard(title = "权限自检") {
            Text(
                audit.summary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = when {
                    audit.items.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                    audit.ready -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.error
                }
            )
            Spacer(Modifier.height(2.dp))
            Text(
                audit.rootHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onRunAudit, enabled = !auditBusy) {
                    Text(if (auditBusy) "检测中…" else "一键自检")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onRootFix, enabled = !rootBusy) {
                    Text(if (rootBusy) "授权中…" else "用 Root 补齐")
                }
            }
            if (audit.items.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                audit.items.forEach { item ->
                    AuditRow(item = item, onFix = { onFixItem(item) })
                }
            }
        }

        SectionCard(title = "自动记录") {
            SettingSwitchRow(
                title = "蓝牙自动记录",
                subtitle = "仅响应选定的设备；后台连接即开始 GPS，断开即停止。",
                checked = serviceOn,
                onCheckedChange = onServiceToggle
            )
            Spacer(Modifier.height(8.dp))
            SettingSwitchRow(
                title = "开机自动后台运行",
                subtitle = "重启后无需打开应用；配合 Root 辅助可静默拉起服务，不跳到前台。",
                checked = bootAutoStart,
                onCheckedChange = onBootAutoStartChange
            )
            SettingSwitchRow(
                title = "仅连指定蓝牙时后台运行",
                subtitle = "未连接指定蓝牙时服务不常驻、不占定位；连上后自动在后台开始，断开即退出。",
                checked = btOnly,
                onCheckedChange = onBtOnlyChange
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRequestPermissions) { Text("检查 / 申请权限") }
            Spacer(Modifier.height(12.dp))
            SettingSwitchRow(
                title = "Root 后台辅助",
                subtitle = "授权后配置后台定位权限，并在系统限制后台启动时用 Root 兜底。",
                checked = rootAssist,
                onCheckedChange = onRootToggle,
                enabled = !rootBusy
            )
            Spacer(Modifier.height(6.dp))
            Text(
                rootStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionCard(title = "触发方式") {
            ModeRow(
                label = "车载免提蓝牙",
                selected = mode == TriggerMode.HANDSFREE,
                onClick = { onModeChange(TriggerMode.HANDSFREE) }
            )
            ModeRow(
                label = "OBD-II (ELM327)",
                selected = mode == TriggerMode.OBD,
                onClick = { onModeChange(TriggerMode.OBD) }
            )
        }

        DeviceGroup(
            title = "车载蓝牙",
            subtitle = "免提模式下用于自动启停 GPS，可随时点选。",
            selectedAddress = deviceAddress,
            paired = paired,
            onRefresh = onRefreshDevices,
            onSelect = onDeviceChange
        )

        DeviceGroup(
            title = "OBD 适配器",
            subtitle = "诊断与数据页独立连接，不依赖上方触发方式。BLE 型适配器可在下面现扫。",
            selectedAddress = obdAddress,
            paired = paired,
            onRefresh = onRefreshDevices,
            onSelect = onObdChange
        )

        SectionCard(title = "BLE 适配器扫描（Bluetooth 4.0+）") {
            Text(
                "只支持 BLE 的新款适配器（Vgate、Vlinker、KONNWEI 等）通常不用系统配对，扫描后直接点选即可。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onScanBle, enabled = !bleScanBusy) {
                Icon(Icons.Filled.Search, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (bleScanBusy) "扫描中…" else "扫描 BLE 设备")
            }
            if (bleDevices.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                bleDevices.forEach { item ->
                    val selected = obdAddress.equals(item.address, true)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                else Color.Transparent
                            )
                            .clickable { onSelectBle(item.address, item.name) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.label, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(
                            "${item.rssi} dBm",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (!bleScanBusy) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "还没有扫描结果。点上面的按钮扫 8 秒；适配器要上电、靠近手机。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionCard(title = "OBD 油耗估算") {
            var tankInput by remember(tankCapacity) { mutableStateOf("%.0f".format(tankCapacity)) }
            OutlinedTextField(
                value = tankInput,
                onValueChange = { input ->
                    tankInput = input
                    input.toDoubleOrNull()?.takeIf { it in 1.0..300.0 }?.let(onTankCapacityChange)
                },
                label = { Text("油箱容量（升）") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "按起止油位各 3 个有效样本的中位数差 × 油箱容量估算；至少需 6 个样本。油位未下降或数据不足时不生成结果。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionCard(title = "GPS 参数") {
            Text("采样间隔：${minInterval} 秒", style = MaterialTheme.typography.bodySmall)
            Text("最小位移：${minMove} 米（过滤怠速漂移）", style = MaterialTheme.typography.bodySmall)
            Text("精度阈值：${minAccuracy} 米", style = MaterialTheme.typography.bodySmall)
        }

        SectionCard(title = "关于") {
            Text(
                "油耗记 v2.8 · 无广告、无账号、数据只存在本机。\n" +
                    "里程由 GPS 计算；加油统计与 OBD 油位差油耗估算相互独立。\n" +
                    "OBD 诊断页可用演示模式在无硬件时体验全部功能。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** 自检行：状态点 + 标题 + 说明 + 修复入口。 */
@Composable
private fun AuditRow(item: AuditItem, onFix: () -> Unit) {
    val color = when {
        item.ok -> MaterialTheme.colorScheme.primary
        item.required -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = CircleShape,
            color = color.copy(alpha = 0.15f),
            modifier = Modifier.size(18.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = if (item.ok) "✓" else "!",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = color
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title + if (item.required) "（必需）" else "",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (item.ok) FontWeight.Normal else FontWeight.Medium
            )
            Text(
                item.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!item.ok && item.fix != AuditFix.NONE) {
            TextButton(onClick = onFix) {
                Text(fixLabel(item.fix), fontSize = 12.sp)
            }
        }
    }
}

private fun fixLabel(fix: AuditFix): String = when (fix) {
    AuditFix.RUNTIME -> "授权"
    AuditFix.APP_SETTINGS -> "去设置"
    AuditFix.LOCATION_SETTINGS -> "开定位"
    AuditFix.BATTERY_SETTINGS -> "加白名单"
    AuditFix.AUTO_START_SETTINGS -> "去开启"
    AuditFix.ROOT_GRANT -> "授权 Root"
    AuditFix.NONE -> ""
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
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
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun ModeRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
    }
}

@Composable
private fun DeviceGroup(
    title: String,
    subtitle: String,
    selectedAddress: String,
    paired: List<Pair<String, String>>,
    onRefresh: () -> Unit,
    onSelect: (String, String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRefresh) { Text("刷新") }
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            if (paired.isEmpty()) {
                Text(
                    "没有找到已配对设备，请先在系统蓝牙里配对。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            paired.forEach { (address, name) ->
                val selected = selectedAddress.equals(address, true)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            else Color.Transparent
                        )
                        .clickable { onSelect(address, name) }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = selected, onClick = { onSelect(address, name) })
                    Column(Modifier.weight(1f)) {
                        Text(name, fontWeight = FontWeight.Medium)
                        Text(
                            address,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** v1.8：OBD 分段油耗卡片（低速 / 中速 / 高速 / 怠速 + 平均）。 */
@Composable
private fun BandFuelCard(
    bands: List<BandStat>,
    liveBands: List<BandStat>,
    source: FuelSource,
    onClear: () -> Unit
) {
    val total = bands.combined()
    val liveTotal = liveBands.combined()
    Card(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "分段油耗（OBD）",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onClear) { Text("清空", fontSize = 12.sp) }
            }
            Text(
                "按车速分档：低速 < 40、中速 40–80、高速 ≥ 80、怠速 ≤ 3 km/h；来源 ${source.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            bands.forEach { band -> BandFuelRow(band) }
            Spacer(Modifier.height(8.dp))
            Text(
                "平均 " + (total.lPer100Km?.let { "${d(it, 2)} L/100km" } ?: "—") +
                    " · 累计 ${d(total.distanceKm, 1)} km / ${d(total.liters, 2)} L",
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            )
            if (liveBands.any { it.seconds > 0 }) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "本次行程：" + d(liveTotal.distanceKm, 2) + " km · " +
                        (liveTotal.lPer100Km?.let { "${d(it, 2)} L/100km" } ?: "—"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (total.distanceKm <= 0.0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "还没有 OBD 行程数据；用 OBD 模式跑一次行程后会自动累计。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun BandFuelRow(band: BandStat) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(band.band.label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(
            band.lPer100Km?.let { "${d(it, 2)} L/100km" } ?: "—",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.width(10.dp))
        Text(
            "${d(band.distanceKm, 1)} km · ${d(band.minutes, 0)} 分",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
