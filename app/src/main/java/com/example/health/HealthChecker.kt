package com.example.health

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.capture.CaptureListenerService
import com.example.data.WibTime

data class HealthSnapshot(
    val notificationAccessEnabled: Boolean,
    val backgroundLocationEnabled: Boolean,
    val fineLocationEnabled: Boolean,
    val postNotificationsEnabled: Boolean,
    val batteryUnrestricted: Boolean,
    val heartbeatStale: Boolean,
    val lastHeartbeatMs: Long,
    val lastSyncMs: Long,
    val oemNeedsAutostartGuide: Boolean,
    val manufacturer: String
) {
    val isHealthy: Boolean
        get() = notificationAccessEnabled && !heartbeatStale

    val coreSetupDone: Boolean
        get() = notificationAccessEnabled && (backgroundLocationEnabled || fineLocationEnabled)
}

object HealthChecker {
    private val autostartManufacturers = setOf("xiaomi", "redmi", "poco", "oppo", "realme", "vivo", "oneplus", "huawei", "honor")

    fun inspect(context: Context, lastHeartbeatMs: Long, lastSyncMs: Long): HealthSnapshot {
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        val notifAccess = enabledPackages.contains(context.packageName)

        val fineLoc = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val bgLoc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else fineLoc

        val postNotifs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true

        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = power.isIgnoringBatteryOptimizations(context.packageName)

        val now = System.currentTimeMillis()
        val hourWib = WibTime.hourOfDay(now)
        val wakingHours = hourWib in 8..22
        val stale = lastHeartbeatMs > 0L && wakingHours && (now - lastHeartbeatMs) > 12 * 3_600_000L

        val mfg = Build.MANUFACTURER.orEmpty()
        val needsAutostart = mfg.lowercase() in autostartManufacturers

        return HealthSnapshot(
            notificationAccessEnabled = notifAccess,
            backgroundLocationEnabled = bgLoc,
            fineLocationEnabled = fineLoc,
            postNotificationsEnabled = postNotifs,
            batteryUnrestricted = batteryOk,
            heartbeatStale = stale,
            lastHeartbeatMs = lastHeartbeatMs,
            lastSyncMs = lastSyncMs,
            oemNeedsAutostartGuide = needsAutostart,
            manufacturer = mfg
        )
    }

    fun requestListenerRebind(context: Context) {
        try {
            val cn = ComponentName(context, CaptureListenerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                NotificationListenerService.requestRebind(cn)
            }
            val pm = context.packageManager
            pm.setComponentEnabledSetting(
                cn,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
            pm.setComponentEnabledSetting(
                cn,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        } catch (_: Exception) {
        }
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val requestIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(requestIntent)
        } catch (_: Exception) {
            openAppDetailsSettings(context)
        }
    }

    fun openOemAutostartSettings(context: Context) {
        val candidates = listOf(
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
            Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"))
        )
        for (candidate in candidates) {
            candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (candidate.resolveActivity(context.packageManager) != null) {
                context.startActivity(candidate)
                return
            }
        }
        openAppDetailsSettings(context)
    }
}
