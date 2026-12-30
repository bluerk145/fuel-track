package com.fueltrack.app.bt

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.fueltrack.app.data.Prefs
import com.fueltrack.app.data.TriggerMode
import com.fueltrack.app.track.TripService

class BluetoothEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        if (!prefs.serviceOn) return

        val action = when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> TripService.ACTION_BLUETOOTH_CONNECTED
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> TripService.ACTION_BLUETOOTH_DISCONNECTED
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_OFF) TripService.ACTION_BLUETOOTH_OFF else return
            }
            else -> return
        }

        if (action != TripService.ACTION_BLUETOOTH_OFF) {
            val address = deviceAddress(intent) ?: return
            val selected = if (prefs.mode == TriggerMode.OBD) prefs.obdAddress else prefs.deviceAddress
            BluetoothMonitor.setAclState(address, action == TripService.ACTION_BLUETOOTH_CONNECTED)
            if (!selected.equals(address, ignoreCase = true)) return
        } else {
            BluetoothMonitor.clearAclStates()
        }

        val pending = goAsync()
        Thread {
            try {
                TripService.start(context.applicationContext, action)
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun deviceAddress(intent: Intent): String? {
        return try {
            val device = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            device?.address
        } catch (e: Exception) {
            null
        }
    }
}
