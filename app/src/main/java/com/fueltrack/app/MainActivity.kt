package com.fueltrack.app

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fueltrack.app.bt.BluetoothMonitor
import com.fueltrack.app.bt.BtGate
import com.fueltrack.app.data.TriggerMode
import com.fueltrack.app.data.TrackerStatus
import com.fueltrack.app.track.TrackerState
import com.fueltrack.app.track.TripService
import com.fueltrack.app.ui.DashboardScreen
import com.fueltrack.app.ui.DiagnosticsScreen
import com.fueltrack.app.ui.FillUpsScreen
import com.fueltrack.app.ui.LiveDataScreen
import com.fueltrack.app.ui.MainViewModel
import com.fueltrack.app.ui.ObdViewModel
import com.fueltrack.app.ui.SettingsScreen
import com.fueltrack.app.ui.theme.FuelTrackTheme
import com.fueltrack.app.util.AuditFix
import com.fueltrack.app.util.AuditItem
import com.fueltrack.app.util.PermissionAudit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FuelTrackTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppRoot()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot() {
    val vm: MainViewModel = viewModel()
    val obdVm: ObdViewModel = viewModel()
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var serviceOn by remember { mutableStateOf(vm.prefs.serviceOn) }
    var paired by remember { mutableStateOf(BluetoothMonitor.pairedDevices(context)) }
    val bleDevices by vm.bleDevices.collectAsState()
    val bleScanBusy by vm.bleScanBusy.collectAsState()
    val tick by vm.settingsTick.collectAsState()

    val fillUps by vm.fillUps.collectAsState()
    val trips by vm.trips.collectAsState()
    val stats by vm.stats.collectAsState()
    val bands by vm.bandStats.collectAsState()
    val liveBands by TrackerState.bands.collectAsState()
    val fuelSource by TrackerState.fuelSource.collectAsState()
    val live by TrackerState.live.collectAsState()
    val status by TrackerState.status.collectAsState()
    val lastError by TrackerState.lastError.collectAsState()
    val rootBusy by vm.rootBusy.collectAsState()
    val rootStatus by vm.rootStatus.collectAsState()
    val audit by vm.audit.collectAsState()
    val auditBusy by vm.auditBusy.collectAsState()

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { vm.runAudit() }

    fun openAppSettings() {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
        )
    }

    /** 各家 ROM 的自启动管理入口，找不到就退回应用详情页。 */
    fun openAutoStartSettings() {
        val candidates = listOf(
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity"
            ),
            ComponentName(
                "com.coloros.oppoguardelf",
                "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"
            ),
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            ),
            ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            )
        )
        for (cn in candidates) {
            try {
                context.startActivity(Intent().setComponent(cn))
                return
            } catch (e: Exception) {
                // 换下一个入口
            }
        }
        openAppSettings()
    }

    fun handleFix(item: AuditItem) {
        when (item.fix) {
            AuditFix.RUNTIME -> {
                val miss = PermissionAudit.missingRuntimePermissions(context)
                if (miss.isNotEmpty()) launcher.launch(miss.toTypedArray()) else vm.runAudit()
            }
            AuditFix.APP_SETTINGS -> openAppSettings()
            AuditFix.LOCATION_SETTINGS ->
                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            AuditFix.BATTERY_SETTINGS -> {
                try {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                } catch (e: Exception) {
                    openAppSettings()
                }
            }
            AuditFix.AUTO_START_SETTINGS -> openAutoStartSettings()
            AuditFix.ROOT_GRANT -> vm.grantMissingWithRoot()
            AuditFix.NONE -> Unit
        }
    }

    fun missingPermissions(): List<String> = PermissionAudit.missingRuntimePermissions(context)

    fun syncService(on: Boolean) {
        serviceOn = on
        vm.prefs.serviceOn = on
        if (!on) {
            TripService.stop(context)
        } else if (BtGate.backgroundAllowed(context, vm.prefs)) {
            TripService.start(context)
        } else {
            // v1.9 门控：指定蓝牙没连上时不在后台常驻，等连上后由广播拉起。
            TrackerState.status.value = TrackerStatus.WAITING
            TrackerState.lastError.value = "已开启；连上指定蓝牙后自动在后台开始记录"
        }
        vm.runAudit()
    }

    LaunchedEffect(Unit) {
        val miss = missingPermissions()
        if (miss.isNotEmpty()) launcher.launch(miss.toTypedArray())
    }

    // 行程结束（状态回到 STOPPED）后刷新分段油耗汇总
    LaunchedEffect(status) {
        if (status == TrackerStatus.STOPPED) vm.reloadBands()
    }


    LaunchedEffect(tick) {
        paired = BluetoothMonitor.pairedDevices(context)
    }

    // 每次切到设置页重新自检一次：从系统设置回来就能看到最新状态。
    LaunchedEffect(tab) {
        if (tab == 4) vm.runAudit()
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("油耗记", fontWeight = FontWeight.Bold)
                        Text("单机 · 无账号", fontSize = 10.sp)
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        bottomBar = {
            Column {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Filled.Home, null) },
                        label = { Text("行程") }
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.Filled.List, null) },
                        label = { Text("加油") }
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Filled.Search, null) },
                        label = { Text("诊断") }
                    )
                    NavigationBarItem(
                        selected = tab == 3,
                        onClick = { tab = 3 },
                        icon = { Icon(Icons.Filled.PlayArrow, null) },
                        label = { Text("数据") }
                    )
                    NavigationBarItem(
                        selected = tab == 4,
                        onClick = { tab = 4 },
                        icon = { Icon(Icons.Filled.Settings, null) },
                        label = { Text("设置") }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> DashboardScreen(
                    live = live,
                    status = status,
                    lastError = lastError,
                    stats = stats,
                    trips = trips,
                    bands = bands,
                    liveBands = liveBands,
                    fuelSource = fuelSource,
                    onRecordOnce = { TripService.recordOnce(context) },
                    onStopRecord = { TripService.stopRecord(context) },
                    onDeleteTrip = { vm.deleteTrip(it) },
                    onClearBands = { vm.clearBandStats() }
                )
                1 -> FillUpsScreen(
                    fillUps = fillUps,
                    onAdd = { o, l, p, ft, nt -> vm.addFillUp(o, l, p, ft, nt) },
                    onDelete = { vm.deleteFillUp(it) },
                    onUpdate = { id, odo, l, p, ft, nt -> vm.updateFillUp(id, odo, l, p, ft, nt) },
                    onExport = {
                        vm.prepareCsvExport { uris ->
                            val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "text/csv"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(send, "导出 CSV 到…"))
                        }
                    }
                )
                2 -> DiagnosticsScreen(vm = obdVm)
                3 -> LiveDataScreen(vm = obdVm)
                else -> SettingsScreen(
                    mode = vm.prefs.mode,
                    deviceAddress = vm.prefs.deviceAddress,
                    obdAddress = vm.prefs.obdAddress,
                    paired = paired,
                    serviceOn = serviceOn,
                    rootAssist = vm.prefs.rootAssist,
                    rootBusy = rootBusy,
                    rootStatus = rootStatus,
                    tankCapacity = vm.prefs.tankCapacityLiters,
                    minInterval = vm.prefs.minIntervalSec,
                    minMove = vm.prefs.minMoveMeters,
                    minAccuracy = vm.prefs.minAccuracyMeters,
                    audit = audit,
                    auditBusy = auditBusy,
                    bootAutoStart = vm.prefs.bootAutoStart,
                    btOnly = vm.prefs.autoStartOnBtOnly,
                    onModeChange = { m: TriggerMode -> vm.setMode(m) },
                    onDeviceChange = { a, n -> vm.setDevice(a, n) },
                    onObdChange = { a, n -> vm.setObdDevice(a, n) },
                    onServiceToggle = { syncService(it) },
                    onRootToggle = { vm.setRootAssist(it) },
                    onTankCapacityChange = { vm.setTankCapacity(it) },
                    onRequestPermissions = {
                        val miss = missingPermissions()
                        if (miss.isNotEmpty()) {
                            launcher.launch(miss.toTypedArray())
                        } else {
                            openAppSettings()
                        }
                    },
                    onRefreshDevices = {
                        paired = BluetoothMonitor.pairedDevices(context)
                        vm.refresh()
                    },
                    onRunAudit = { vm.runAudit() },
                    onRootFix = { vm.grantMissingWithRoot() },
                    onFixItem = { handleFix(it) },
                    onBootAutoStartChange = { vm.setBootAutoStart(it) },
                    onBtOnlyChange = { vm.setAutoStartOnBtOnly(it) },
                    bleDevices = bleDevices,
                    bleScanBusy = bleScanBusy,
                    onScanBle = { vm.startBleScan() },
                    onSelectBle = { a, n -> vm.setObdDevice(a, n) }
                )
            }
        }
    }

    LaunchedEffect(tick) {
        if (vm.prefs.serviceOn) TripService.start(context)
    }
}
