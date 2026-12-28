package com.hnlauncher.tv.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import com.hnlauncher.tv.model.AppEntry
import java.util.Locale

class AppRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val selfPackage: String = context.packageName

    @Volatile
    private var cachedApps: List<AppEntry> = emptyList()

    fun getCachedApps(): List<AppEntry> = cachedApps

    fun refreshApps(): List<AppEntry> {
        val byPackage = LinkedHashMap<String, AppEntry>(64)

        // 1. Prefer Android TV Leanback launchable activities first
        val leanbackIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        for (info in queryActivitiesSafe(leanbackIntent)) {
            addIfValid(byPackage, info, isLeanback = true)
        }

        // 2. Discover standard Android LAUNCHER activities (deduplicated by package)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (info in queryActivitiesSafe(launcherIntent)) {
            addIfValid(byPackage, info, isLeanback = false)
        }

        val sorted = byPackage.values.sortedBy { it.label.lowercase(Locale.ROOT) }
        cachedApps = sorted
        return sorted
    }

    fun getFeaturedMainApps(apps: List<AppEntry>): List<AppEntry> {
        val result = ArrayList<AppEntry>(3)

        // YouTube (TV edition first, then mobile edition)
        findFirstMatch(
            apps,
            exactPackages = listOf(
                "com.google.android.youtube.tv",
                "com.google.android.youtube.tvmusic",
                "com.google.android.youtube",
                "com.liskovsoft.smarttubetv.beta",
                "org.smarttube.stable"
            ),
            labelContains = listOf("youtube")
        )?.let { result.add(it) }

        // Google Play Store
        findFirstMatch(
            apps,
            exactPackages = listOf("com.android.vending"),
            labelContains = listOf("play store")
        )?.let { if (result.none { r -> r.packageName == it.packageName }) result.add(it) }

        // Android System Settings (only if actually installed & launchable)
        findFirstMatch(
            apps,
            exactPackages = listOf("com.android.tv.settings", "com.android.settings"),
            labelContains = listOf("settings")
        )?.let { if (result.none { r -> r.packageName == it.packageName }) result.add(it) }

        return result
    }

    private fun findFirstMatch(
        apps: List<AppEntry>,
        exactPackages: List<String>,
        labelContains: List<String>
    ): AppEntry? {
        for (pkg in exactPackages) {
            apps.firstOrNull { it.packageName == pkg }?.let { return it }
        }
        return apps.firstOrNull { entry ->
            val lower = entry.label.lowercase(Locale.ROOT)
            labelContains.any { lower == it || lower.contains(it) }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryActivitiesSafe(intent: Intent): List<ResolveInfo> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun addIfValid(
        map: MutableMap<String, AppEntry>,
        info: ResolveInfo,
        isLeanback: Boolean
    ) {
        val activityInfo = info.activityInfo ?: return
        val pkg = activityInfo.packageName ?: return
        if (pkg == selfPackage || map.containsKey(pkg)) return
        if (!activityInfo.enabled) return

        val label = try {
            info.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
        } catch (_: Throwable) {
            pkg
        }

        val icon = try {
            info.loadIcon(pm)
        } catch (_: Throwable) {
            null
        }

        val banner = try {
            activityInfo.loadBanner(pm) ?: activityInfo.applicationInfo?.loadBanner(pm)
        } catch (_: Throwable) {
            null
        }

        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(if (isLeanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER)
            component = ComponentName(pkg, activityInfo.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }

        map[pkg] = AppEntry(
            label = label,
            packageName = pkg,
            activityName = activityInfo.name,
            icon = icon,
            banner = banner,
            isLeanback = isLeanback,
            launchIntent = launchIntent
        )
    }

    fun isPackageStillInstalled(packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }
}
