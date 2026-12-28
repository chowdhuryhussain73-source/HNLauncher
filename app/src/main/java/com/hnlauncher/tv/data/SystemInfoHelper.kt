package com.hnlauncher.tv.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.util.Locale

data class BatteryInfo(
    val percent: Int,
    val isCharging: Boolean,
    val hasBattery: Boolean
)

data class SystemSummary(
    val freeRamMb: Long,
    val totalRamMb: Long,
    val freeStorageGb: Double,
    val totalStorageGb: Double,
    val model: String,
    val manufacturer: String,
    val hardware: String,
    val androidVersion: String,
    val apiLevel: Int,
    val resolution: String
)

object SystemInfoHelper {

    fun read(context: Context): SystemSummary {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        var freeRamMb = 0L
        var totalRamMb = 0L
        if (am != null) {
            try {
                am.getMemoryInfo(memInfo)
                freeRamMb = memInfo.availMem / (1024L * 1024L)
                totalRamMb = memInfo.totalMem / (1024L * 1024L)
            } catch (_: Throwable) {
            }
        }

        var freeStorageGb = 0.0
        var totalStorageGb = 0.0
        try {
            val stat = StatFs(Environment.getDataDirectory().path)
            freeStorageGb = stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
            totalStorageGb = stat.totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        } catch (_: Throwable) {
        }

        val dm = context.resources.displayMetrics
        val resolution = "${dm.widthPixels} × ${dm.heightPixels}"

        return SystemSummary(
            freeRamMb = freeRamMb,
            totalRamMb = totalRamMb,
            freeStorageGb = freeStorageGb,
            totalStorageGb = totalStorageGb,
            model = Build.MODEL ?: "Android TV",
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            hardware = Build.HARDWARE ?: Build.BOARD ?: "Unknown",
            androidVersion = Build.VERSION.RELEASE ?: "?",
            apiLevel = Build.VERSION.SDK_INT,
            resolution = resolution
        )
    }

    fun readBattery(context: Context): BatteryInfo {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent == null) {
                BatteryInfo(percent = -1, isCharging = false, hasBattery = false)
            } else {
                val present = intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL ||
                    plugged != 0
                val percent = if (level >= 0 && scale > 0) (level * 100) / scale else -1
                BatteryInfo(percent = percent, isCharging = isCharging, hasBattery = present && percent >= 0)
            }
        } catch (_: Throwable) {
            BatteryInfo(percent = -1, isCharging = false, hasBattery = false)
        }
    }

    fun formatBatteryLabel(battery: BatteryInfo): String {
        return when {
            battery.hasBattery && battery.isCharging -> "⚡ ${battery.percent}%"
            battery.hasBattery -> "▮ ${battery.percent}%"
            else -> "⚡ AC"
        }
    }

    fun formatCompactBadge(summary: SystemSummary): String {
        val freeGb = String.format(Locale.US, "%.1f", summary.freeStorageGb)
        return "RAM ${summary.freeRamMb}MB  •  ${freeGb}GB FREE"
    }
}
