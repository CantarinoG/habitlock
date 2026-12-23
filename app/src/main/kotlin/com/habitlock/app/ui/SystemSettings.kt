package com.habitlock.app.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Checks for, and shortcuts to, the system permissions the app depends on. */
object SystemSettings {
    val isXiaomi: Boolean = Build.MANUFACTURER.equals("xiaomi", ignoreCase = true) ||
        Build.MANUFACTURER.equals("redmi", ignoreCase = true) ||
        Build.MANUFACTURER.equals("poco", ignoreCase = true)

    fun hasNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)

    /** Whether the block guard accessibility service is switched on. */
    fun isBlockGuardEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return enabled.split(':').any { it.startsWith("${context.packageName}/") && it.endsWith("BlockGuardService") }
    }

    fun accessibilityIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun overlayIntent(context: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

    fun batteryOptimizationIntent(context: Context) =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

    fun appDetailsIntent(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    /** MIUI's Autostart list. No public API reads its state, so the user confirms it manually. */
    fun autostartIntent(context: Context): Intent = firstResolvable(
        context,
        Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        ),
        fallback = appDetailsIntent(context),
    )

    /** MIUI's per-app permission editor ("Display pop-up windows while running in the background"). */
    fun miuiPermissionEditorIntent(context: Context): Intent = firstResolvable(
        context,
        Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", context.packageName),
        fallback = appDetailsIntent(context),
    )

    private fun firstResolvable(context: Context, candidate: Intent, fallback: Intent): Intent =
        if (candidate.resolveActivity(context.packageManager) != null) candidate else fallback
}
