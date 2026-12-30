package com.fueltrack.app.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fueltrack.app.data.Prefs
import com.fueltrack.app.bt.BtGate
import com.fueltrack.app.data.TriggerMode

/** 自检项的修复方式。 */
enum class AuditFix {
    /** 系统运行时权限弹窗（可一次申请多项）。 */
    RUNTIME,

    /** 应用详情页：后台定位等只能在系统设置里授予。 */
    APP_SETTINGS,

    /** 系统定位开关。 */
    LOCATION_SETTINGS,

    /** 电池优化白名单（后台保活）。 */
    BATTERY_SETTINGS,

    /** 自启动 / 后台运行管理（ColorOS 等）。 */
    AUTO_START_SETTINGS,

    /** 用 Root 一次性补齐权限。 */
    ROOT_GRANT,

    /** 无需操作。 */
    NONE
}

data class AuditItem(
    val id: String,
    val title: String,
    val detail: String,
    val required: Boolean,
    val ok: Boolean,
    val fix: AuditFix = AuditFix.NONE
)

data class AuditReport(
    val items: List<AuditItem> = emptyList(),
    val rootAvailable: Boolean = false
) {
    val missingRequired: List<AuditItem> get() = items.filter { it.required && !it.ok }
    val warnings: List<AuditItem> get() = items.filter { !it.required && !it.ok }
    val ready: Boolean get() = items.isNotEmpty() && missingRequired.isEmpty()

    val summary: String
        get() = when {
            items.isEmpty() -> "尚未自检，点「一键自检」检查权限是否足够"
            missingRequired.isEmpty() && warnings.isEmpty() -> "全部通过：后台自动记录里程可用"
            missingRequired.isEmpty() -> "必需权限已齐全，另有 ${warnings.size} 项建议项未满足"
            else -> "缺少 ${missingRequired.size} 项必需权限，后台自动记录不可用"
        }

    val rootHint: String
        get() = if (rootAvailable) {
            "Root 可用：可一键补齐权限并静默拉起后台服务"
        } else {
            "未检测到 Root：后台启动依赖系统权限与自启动白名单"
        }
}

/**
 * 权限自检：把「蓝牙连上后能否在后台安静地开始算里程」拆成可逐项判定的检查项，
 * 每项都带一个可执行的修复入口，避免用户靠猜。
 */
object PermissionAudit {

    /** 可通过系统弹窗一次性申请的运行时权限。 */
    fun runtimePermissions(): List<String> {
        val list = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 31) {
            list += Manifest.permission.BLUETOOTH_CONNECT
            list += Manifest.permission.BLUETOOTH_SCAN
        }
        if (Build.VERSION.SDK_INT >= 33) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list
    }

    fun isGranted(ctx: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    fun missingRuntimePermissions(ctx: Context): List<String> =
        runtimePermissions().filter { !isGranted(ctx, it) }

    fun run(ctx: Context, rootAvailable: Boolean): AuditReport {
        val items = mutableListOf<AuditItem>()

        // 1. 定位（GPS 里程的基础）
        val fine = isGranted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = isGranted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
        items += AuditItem(
            id = "location_fine",
            title = "精确定位",
            detail = if (fine) "已授权，可获取 GPS 里程" else "未授权，无法计算里程",
            required = true,
            ok = fine,
            fix = AuditFix.RUNTIME
        )
        items += AuditItem(
            id = "location_coarse",
            title = "大致定位",
            detail = if (coarse) "已授权" else "未授权，定位请求会被系统拒绝",
            required = true,
            ok = coarse,
            fix = AuditFix.RUNTIME
        )

        // 2. 后台定位（息屏 / 退后台仍记录）
        if (Build.VERSION.SDK_INT >= 29) {
            val background = isGranted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            items += AuditItem(
                id = "location_background",
                title = "后台定位",
                detail = if (background) {
                    "已授权，息屏后仍继续记录"
                } else {
                    "未授权；Android 11 起只能在应用详情里选「始终允许」"
                },
                required = true,
                ok = background,
                fix = AuditFix.APP_SETTINGS
            )
        }

        // 3. 通知（前台服务常驻通知）
        if (Build.VERSION.SDK_INT >= 33) {
            val notify = isGranted(ctx, Manifest.permission.POST_NOTIFICATIONS)
            items += AuditItem(
                id = "notification",
                title = "通知",
                detail = if (notify) "已授权，记录状态可见" else "未授权，后台记录时看不到状态",
                required = true,
                ok = notify,
                fix = AuditFix.RUNTIME
            )
        }
        val channelOn = try {
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        } catch (e: Exception) {
            true
        }
        items += AuditItem(
            id = "notification_channel",
            title = "通知未关闭",
            detail = if (channelOn) "通知开关正常" else "系统里关闭了通知，前台服务提示会被隐藏",
            required = false,
            ok = channelOn,
            fix = AuditFix.APP_SETTINGS
        )

        // 4. 蓝牙
        if (Build.VERSION.SDK_INT >= 31) {
            val connect = isGranted(ctx, Manifest.permission.BLUETOOTH_CONNECT)
            val scan = isGranted(ctx, Manifest.permission.BLUETOOTH_SCAN)
            items += AuditItem(
                id = "bluetooth",
                title = "蓝牙（连接 / 扫描）",
                detail = if (connect && scan) {
                    "已授权，可监听选定设备的连接"
                } else {
                    "未全部授权：连接=${yn(connect)}，扫描=${yn(scan)}"
                },
                required = true,
                ok = connect && scan,
                fix = AuditFix.RUNTIME
            )
        }

        // 5. 系统定位开关
        val locationOn = isLocationEnabled(ctx)
        items += AuditItem(
            id = "location_switch",
            title = "系统定位开关",
            detail = if (locationOn) "已开启" else "已关闭，GPS 无法工作",
            required = true,
            ok = locationOn,
            fix = AuditFix.LOCATION_SETTINGS
        )

        // 6. 已选触发设备
        val prefs = Prefs(ctx)
        val isObd = prefs.mode == TriggerMode.OBD
        val selectedAddress = if (isObd) prefs.obdAddress else prefs.deviceAddress
        val selectedName = if (isObd) prefs.obdName else prefs.deviceName
        items += AuditItem(
            id = "device",
            title = "已选触发设备",
            detail = if (selectedAddress.isBlank()) {
                "还没有选择${if (isObd) " OBD 适配器" else "车载蓝牙"}，不会自动开始记录"
            } else {
                "当前：${selectedName.ifBlank { selectedAddress }}（$selectedAddress）"
            },
            required = false,
            ok = selectedAddress.isNotBlank(),
            fix = AuditFix.NONE
        )

        // 7. 电池优化白名单
        val batteryOk = isIgnoringBatteryOptimizations(ctx)
        items += AuditItem(
            id = "battery",
            title = "电池优化白名单",
            detail = if (batteryOk) "已加入白名单，后台不易被杀" else "未加入，长时间后台可能被系统清理",
            required = false,
            ok = batteryOk,
            fix = AuditFix.BATTERY_SETTINGS
        )

        // 8. 自启动管理
        items += AuditItem(
            id = "autostart",
            title = "自启动 / 后台运行",
            detail = if (prefs.rootAssist) {
                "Root 辅助已开启，可在系统限制后台启动时静默拉起服务"
            } else {
                "ColorOS 等系统需手动允许自启动与后台运行；开启 Root 辅助可绕过"
            },
            required = false,
            ok = prefs.rootAssist,
            fix = AuditFix.AUTO_START_SETTINGS
        )

        // 10. 后台运行门控（v1.9：仅连指定蓝牙时才后台运行）
        val gateOn = prefs.autoStartOnBtOnly
        val gateConnected = BtGate.targetConnected(ctx, prefs)
        items += AuditItem(
            id = "bt_gate",
            title = "后台运行门控",
            detail = when {
                !gateOn -> "已关闭：不连蓝牙也会在后台常驻"
                selectedAddress.isBlank() -> "未选择设备，门控暂不生效"
                gateConnected -> "指定蓝牙已连接，允许后台运行"
                else -> "指定蓝牙未连接，服务不会在后台常驻"
            },
            required = false,
            ok = !gateOn || gateConnected,
            fix = AuditFix.NONE
        )

        // 9. Root 可用性
        items += AuditItem(
            id = "root",
            title = "Root 可用性",
            detail = if (rootAvailable) {
                "已获取 root，可静默授权与启动服务"
            } else {
                "未获取 root（可选）；不影响普通权限流程"
            },
            required = false,
            ok = rootAvailable,
            fix = if (rootAvailable) AuditFix.NONE else AuditFix.ROOT_GRANT
        )

        return AuditReport(items = items, rootAvailable = rootAvailable)
    }

    private fun yn(value: Boolean): String = if (value) "已授权" else "未授权"

    private fun isLocationEnabled(ctx: Context): Boolean {
        return try {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (Build.VERSION.SDK_INT >= 28) {
                lm?.isLocationEnabled == true
            } else {
                @Suppress("DEPRECATION")
                Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.LOCATION_MODE) !=
                    Settings.Secure.LOCATION_MODE_OFF
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun isIgnoringBatteryOptimizations(ctx: Context): Boolean = try {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    } catch (e: Exception) {
        false
    }
}
