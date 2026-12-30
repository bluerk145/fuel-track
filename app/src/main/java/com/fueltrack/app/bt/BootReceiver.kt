package com.fueltrack.app.bt

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fueltrack.app.data.Prefs
import com.fueltrack.app.track.TripService

/**
 * 开机自启：把「蓝牙一连接就在后台算里程」的前半段准备好。
 *
 * v1.9 起受 [BtGate] 门控：没有连上指定蓝牙就不启动，等服务由蓝牙连接广播拉起，
 * 避免后台长期常驻。开了 Root 辅助时走 root 静默通道，不会把界面顶到前台。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON"
        ) return

        val prefs = Prefs(context)
        if (!prefs.serviceOn || !prefs.bootAutoStart) return
        // 门控：只有指定蓝牙已连接才允许后台启动
        if (!BtGate.backgroundAllowed(context, prefs)) return

        val app = context.applicationContext
        if (prefs.rootAssist && RootHelper.isAvailable() && RootHelper.startService(app, null, true)) return
        try {
            TripService.start(app)
        } catch (e: Exception) {
            // 系统限制后台启动时交给通知栏手动开启，不影响其他功能。
        }
    }
}
