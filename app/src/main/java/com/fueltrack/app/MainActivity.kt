package com.fueltrack.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fueltrack.app.bt.BluetoothMonitor
import com.fueltrack.app.data.TriggerMode
import com.fueltrack.app.track.TrackerState
import com.fueltrack.app.track.TripService
import com.fueltrack.app.ui.DashboardScreen
import com.fueltrack.app.ui.FillUpsScreen
import com.fueltrack.app.ui.MainViewModel
import com.fueltrack.app.ui.SettingsScreen
import com.fueltrack.app.ui.theme.FuelTrackTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FuelTrackTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppRoot()
                }
            }
        }
    }
}

private fun requiredPermissions(): List<String> {
    val list = mutableListOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )
    if (Build.VERSION.SDK_INT >= 31) {
        list += Manifest.permission.BLUETOOTH_CONNECT
        list += Manifest.permission.BLUETOOTH_SCAN
    }
    if (Build.VERSION.SDK_INT >= 33) {
        list += "android.permission.POST_NOTIFICATIONS"
    }
    return list
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot() {
    val vm: MainViewModel = viewModel()
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var serviceOn by remember { mutableStateOf(vm.prefs.serviceOn) }
    var paired by remember { mutableStateOf(BluetoothMonitor.pairedDevices(context)) }
    val tick by vm.settingsTick.collectAsState()

    val fillUps by vm.fillUps.collectAsState()
    val trips by vm.trips.collectAsState()
    val stats by vm.stats.collectAsState()
    val live by TrackerState.live.collectAsState()
    val status by TrackerState.status.collectAsState()

    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    fun missingPermissions(): List<String> = requiredPermissions().filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }

    fun syncService(on: Boolean) {
        serviceOn = on
        vm.prefs.serviceOn = on
        if (on) TripService.start(context) else TripService.stop(context)
    }

    LaunchedEffect(Unit) {
        val miss = missingPermissions()
        if (miss.isNotEmpty()) launcher.launch(miss.toTypedArray())
    }

    LaunchedEffect(tick) {
        paired = BluetoothMonitor.pairedDevices(context)
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("油耗记") },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors()
            )
        },
        bottomBar = {
            NavigationBar {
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
                    icon = { Icon(Icons.Filled.Settings, null) },
                    label = { Text("设置") }
                )
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> DashboardScreen(
                    live = live,
                    status = status,
                    stats = stats,
                    trips = trips,
                    onRecordOnce = { TripService.recordOnce(context) },
                    onStopRecord = {
                        context.startService(
                            Intent(context, TripService::class.java)
                                .setAction(TripService.ACTION_STOP_RECORD)
                        )
                    },
                    onDeleteTrip = { vm.deleteTrip(it) }
                )
                1 -> FillUpsScreen(
                    fillUps = fillUps,
                    onAdd = { o, l, p, ft, nt -> vm.addFillUp(o, l, p, ft, nt) },
                    onDelete = { vm.deleteFillUp(it) },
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
                else -> SettingsScreen(
                    mode = vm.prefs.mode,
                    deviceAddress = vm.prefs.deviceAddress,
                    obdAddress = vm.prefs.obdAddress,
                    paired = paired,
                    serviceOn = serviceOn,
                    minInterval = vm.prefs.minIntervalSec,
                    minMove = vm.prefs.minMoveMeters,
                    minAccuracy = vm.prefs.minAccuracyMeters,
                    onModeChange = { m: TriggerMode -> vm.setMode(m) },
                    onDeviceChange = { a, n -> vm.setDevice(a, n) },
                    onObdChange = { a, n -> vm.setObdDevice(a, n) },
                    onServiceToggle = { syncService(it) },
                    onRequestPermissions = {
                        val miss = missingPermissions()
                        if (miss.isEmpty()) {
                            vm.refresh()
                        } else {
                            launcher.launch(miss.toTypedArray())
                        }
                    },
                    onRefreshDevices = {
                        paired = BluetoothMonitor.pairedDevices(context)
                        vm.refresh()
                    }
                )
            }
        }
    }

    LaunchedEffect(tick) {
        if (vm.prefs.serviceOn) TripService.start(context)
    }
}
