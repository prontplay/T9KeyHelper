package com.applemusickeyhelper

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.accessibility.AccessibilityManager

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val icon: Drawable?
)

object AppHelperUtils {

    private const val DEFAULT_LAUNCHER3_PACKAGE = "com.android.launcher3"

    private val KNOWN_FALLBACK_LABELS = mapOf(
        "com.apple.android.music" to "Apple Music",
        "com.spotify.music" to "Spotify",
        "com.google.android.apps.youtube.music" to "YouTube Music",
        "com.google.android.youtube" to "YouTube",
        "com.amazon.mp3" to "Amazon Music",
        "jp.co.linecorp.linemusic.android" to "LINE MUSIC",
        "com.soundcloud.android" to "SoundCloud",
        "org.videolan.vlc" to "VLC",
        "com.maxmpz.audioplayer" to "Poweramp"
    )

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val targetComponent = ComponentName(context, AppleMusicAccessibilityService::class.java)

        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val enabledServices = am?.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        ).orEmpty()
        if (enabledServices.any { info ->
                val si = info.resolveInfo?.serviceInfo ?: return@any false
                ComponentName(si.packageName, si.name) == targetComponent
            }
        ) {
            return true
        }

        val accessibilityEnabled = Settings.Secure.getInt(
            context.contentResolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            0
        ) == 1
        if (!accessibilityEnabled) return false

        val settingValue = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        return settingValue.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == targetComponent
        }
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val targetComponent = ComponentName(context, MediaSessionNotificationListener::class.java)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (nm != null) {
                return nm.isNotificationListenerAccessGranted(targetComponent)
            }
        }

        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?: return false
        return flat.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == targetComponent
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val packageUri = Uri.parse("package:${context.packageName}")
        val candidates = if (!isIgnoringBatteryOptimizations(context)) {
            listOf(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
            )
        } else {
            listOf(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
            )
        }

        for (intent in candidates) {
            try {
                context.startActivity(intent)
                return
            } catch (_: Exception) {
                // Try next fallback intent.
            }
        }
    }

    fun requestNotificationListenerRebind(context: Context) {
        try {
            NotificationListenerService.requestRebind(
                ComponentName(context, MediaSessionNotificationListener::class.java)
            )
        } catch (_: Exception) {
            // Ignore if the system cannot rebind immediately.
        }
    }

    fun getInstalledLauncherApps(
        context: Context,
        priorityPackages: List<String> = emptyList()
    ): List<InstalledAppItem> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = queryIntentActivitiesCompat(pm, intent)

        val map = linkedMapOf<String, InstalledAppItem>()
        for (ri in resolveInfos) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || map.containsKey(pkg)) continue
            val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
                ?: KNOWN_FALLBACK_LABELS[pkg]
                ?: pkg
            val icon = try {
                ri.loadIcon(pm)
            } catch (_: Exception) {
                null
            }
            map[pkg] = InstalledAppItem(packageName = pkg, label = label, icon = icon)
        }

        val priorityIndex = priorityPackages.withIndex().associate { (idx, pkg) -> pkg to idx }
        return map.values.sortedWith(
            compareBy<InstalledAppItem> { item ->
                priorityIndex[item.packageName] ?: Int.MAX_VALUE
            }.thenBy { item ->
                item.label.lowercase()
            }.thenBy { item ->
                item.packageName
            }
        )
    }

    fun getDefaultMediaWhitelist(context: Context): Set<String> {
        val pm = context.packageManager
        val matched = linkedSetOf<String>()
        for (pkg in KeyHelperConfig.PRIORITY_MEDIA_PACKAGES) {
            if (isPackageInstalled(pm, pkg)) {
                matched.add(pkg)
            }
        }
        return if (matched.isNotEmpty()) {
            matched
        } else {
            setOf(KeyHelperConfig.APPLE_MUSIC_PACKAGE)
        }
    }

    private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
        return try {
            if (pm.getLaunchIntentForPackage(packageName) != null) {
                true
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(packageName, 0)
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun getAppLabel(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(appInfo)?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
                ?: KNOWN_FALLBACK_LABELS[packageName]
                ?: "未インストールアプリ"
        } catch (_: Exception) {
            KNOWN_FALLBACK_LABELS[packageName] ?: "未インストールアプリ"
        }
    }

    fun getAppIcon(context: Context, packageName: String): Drawable? {
        return try {
            context.packageManager.getApplicationIcon(packageName)
        } catch (_: Exception) {
            null
        }
    }

    fun getInstalledHomePackages(context: Context): Set<String> {
        val pm = context.packageManager
        val result = linkedSetOf(DEFAULT_LAUNCHER3_PACKAGE)
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

        try {
            val defaultResolve = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(homeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            val defaultPkg = defaultResolve?.activityInfo?.packageName
            if (!defaultPkg.isNullOrEmpty() && defaultPkg != "android") {
                result.add(defaultPkg)
            }
        } catch (_: Exception) {
            // Ignore
        }

        try {
            for (ri in queryIntentActivitiesCompat(pm, homeIntent)) {
                val pkg = ri.activityInfo?.packageName
                if (!pkg.isNullOrEmpty() && pkg != "android") {
                    result.add(pkg)
                }
            }
        } catch (_: Exception) {
            // Ignore
        }

        return result
    }

    private fun queryIntentActivitiesCompat(
        pm: PackageManager,
        intent: Intent
    ): List<android.content.pm.ResolveInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
    }
}
