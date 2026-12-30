package com.fueltrack.app.bt

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.os.Build
import com.fueltrack.app.track.TripService
import java.util.concurrent.TimeUnit

data class RootResult(val success: Boolean, val message: String)

object RootHelper {

    /** su 是否真的可用（uid=0）。只做一次轻量探测，不产生副作用。 */
    fun isAvailable(): Boolean {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val finished = process.waitFor(4, TimeUnit.SECONDS)
            if (!finished) process.destroyForcibly()
            finished && output.contains("uid=0")
        } catch (e: Exception) {
            false
        } finally {
            try { process?.destroy() } catch (e: Exception) { }
        }
    }

    fun enable(context: Context): RootResult {
        val pkg = context.packageName
        val commands = mutableListOf(
            "pm grant $pkg ${Manifest.permission.ACCESS_FINE_LOCATION}",
            "pm grant $pkg ${Manifest.permission.ACCESS_COARSE_LOCATION}"
        )
        if (Build.VERSION.SDK_INT >= 29) {
            commands += "pm grant $pkg ${Manifest.permission.ACCESS_BACKGROUND_LOCATION}"
        }
        if (Build.VERSION.SDK_INT >= 31) {
            commands += "pm grant $pkg ${Manifest.permission.BLUETOOTH_CONNECT}"
            commands += "pm grant $pkg ${Manifest.permission.BLUETOOTH_SCAN}"
        }
        if (Build.VERSION.SDK_INT >= 33) {
            commands += "pm grant $pkg ${Manifest.permission.POST_NOTIFICATIONS}"
        }
        val result = run(commands, 60)
        return if (result.success) {
            result.copy(message = "Root 已授权，后台定位与蓝牙权限已配置")
        } else {
            result
        }
    }

    /** 权限自检里「用 Root 补齐」：只针对传入的、确实缺失的权限。 */
    fun grantPermissions(context: Context, permissions: List<String>): RootResult {
        val missing = permissions.filter { it.isNotBlank() }.distinct()
        if (missing.isEmpty()) return RootResult(true, "没有需要补齐的权限")
        val pkg = context.packageName
        val result = run(missing.map { "pm grant $pkg $it" }, 30)
        return if (result.success) {
            result.copy(message = "已用 Root 补齐 ${missing.size} 项权限")
        } else {
            result
        }
    }

    fun startService(context: Context, action: String?, foreground: Boolean): Boolean {
        val component = ComponentName(context, TripService::class.java).flattenToShortString()
        val command = buildString {
            append(if (foreground) "am start-foreground-service" else "am startservice")
            append(" -n ").append(component)
            if (!action.isNullOrBlank()) append(" -a ").append(action)
        }
        return run(listOf(command), 15).success
    }

    private fun run(commands: List<String>, timeoutSeconds: Long): RootResult {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su").redirectErrorStream(true).start()
            process.outputStream.bufferedWriter().use { writer ->
                commands.forEach { writer.appendLine(it) }
                writer.appendLine("exit")
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return RootResult(false, "Root 授权或命令执行超时")
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            val failed = process.exitValue() != 0 || output.contains(
                Regex("failure|exception|denied|not allowed|error", RegexOption.IGNORE_CASE)
            )
            if (failed) {
                RootResult(false, output.ifBlank { "Root 命令执行失败（exit ${process.exitValue()}）" })
            } else {
                RootResult(true, output)
            }
        } catch (e: Exception) {
            RootResult(false, e.message ?: "无法执行 su")
        } finally {
            process?.destroy()
        }
    }
}
