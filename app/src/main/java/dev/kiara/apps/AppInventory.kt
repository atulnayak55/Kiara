package dev.kiara.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import dev.kiara.KiaraLog

data class LaunchableApp(
    val label: String,
    val packageName: String,
    val alias: String,
) {
    fun toPromptLine(): String = """{"app":${json(alias)},"label":${json(label)}}"""

    fun toLogLine(): String = """{"app":${json(alias)},"label":${json(label)},"package":${json(packageName)}}"""

    private fun json(value: String): String {
        return buildString {
            append('"')
            value.forEach { char ->
                when (char) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(char)
                }
            }
            append('"')
        }
    }
}

object AppInventory {
    private val packageAliases = mapOf(
        "com.google.android.GoogleCamera" to "camera",
        "com.google.android.apps.photos" to "photos",
        "com.google.android.gm" to "gmail",
        "com.whatsapp" to "whatsapp",
        "com.android.chrome" to "chrome",
        "com.google.android.apps.maps" to "maps",
        "com.google.android.calendar" to "calendar",
        "com.google.android.deskclock" to "clock",
        "com.google.android.apps.messaging" to "messages",
        "com.google.android.dialer" to "phone",
        "com.google.android.contacts" to "contacts",
        "com.android.settings" to "settings",
        "com.google.android.youtube" to "youtube",
        "com.google.android.apps.docs" to "drive",
        "com.google.android.apps.nbu.files" to "files",
        "com.google.android.calculator" to "calculator",
        "com.google.android.apps.tachyon" to "meet",
        "com.android.vending" to "play_store",
    )

    private val importantLabelWords = listOf(
        "camera",
        "photos",
        "gallery",
        "files",
        "gmail",
        "mail",
        "whatsapp",
        "telegram",
        "chrome",
        "browser",
        "maps",
        "calendar",
        "clock",
        "messages",
        "phone",
        "contacts",
        "settings",
        "youtube",
        "drive",
        "docs",
        "sheets",
        "slides",
        "meet",
        "play store",
        "calculator",
        "recorder",
        "notes",
    )

    private val importantPackages = setOf(
        "com.google.android.GoogleCamera",
        "com.google.android.apps.photos",
        "com.google.android.gm",
        "com.whatsapp",
        "com.android.chrome",
        "com.google.android.apps.maps",
        "com.google.android.calendar",
        "com.google.android.deskclock",
        "com.google.android.apps.messaging",
        "com.google.android.dialer",
        "com.google.android.contacts",
        "com.android.settings",
        "com.google.android.youtube",
        "com.google.android.apps.docs",
        "com.google.android.apps.nbu.files",
        "com.google.android.calculator",
    )

    fun curatedLauncherApps(context: Context): List<LaunchableApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val rawApps = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .mapNotNull { resolveInfo ->
                val packageName = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                if (packageName == context.packageName) return@mapNotNull null
                val label = resolveInfo.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isBlank()) return@mapNotNull null
                val appInfo = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull()
                if (!shouldKeep(label, packageName, appInfo)) return@mapNotNull null
                LaunchableApp(
                    label = label,
                    packageName = packageName,
                    alias = packageAliases[packageName] ?: aliasFromLabel(label),
                )
            }
            .distinctBy { it.packageName }
            .plus(importantPackages.mapNotNull { packageName ->
                if (packageName == context.packageName) return@mapNotNull null
                if (pm.getLaunchIntentForPackage(packageName) == null) return@mapNotNull null
                val appInfo = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull()
                    ?: return@mapNotNull null
                val label = pm.getApplicationLabel(appInfo)?.toString()?.trim().orEmpty()
                if (label.isBlank()) return@mapNotNull null
                LaunchableApp(
                    label = label,
                    packageName = packageName,
                    alias = packageAliases[packageName] ?: aliasFromLabel(label),
                )
            })
            .distinctBy { it.packageName }
            .sortedWith(compareBy<LaunchableApp> { priority(it) }.thenBy { it.label.lowercase() })
            .take(80)
        val apps = uniquifyAliases(rawApps)
        KiaraLog.d("apps.curated", "count=${apps.size}\n${apps.joinToString("\n") { it.toLogLine() }}")
        return apps
    }

    fun toPrompt(context: Context): String {
        val apps = curatedLauncherApps(context)
        return if (apps.isEmpty()) {
            "No launcher apps found."
        } else {
            apps.joinToString(separator = "\n") { it.toPromptLine() }
        }
    }

    fun resolvePackage(context: Context, appRef: String): String? {
        if (appRef.contains('.')) return appRef
        val normalized = appRef.trim().lowercase()
        return curatedLauncherApps(context).firstOrNull { app ->
            app.alias == normalized || app.label.lowercase() == normalized
        }?.packageName
    }

    private fun shouldKeep(label: String, packageName: String, appInfo: ApplicationInfo?): Boolean {
        if (packageName in importantPackages) return true
        val lowerLabel = label.lowercase()
        if (importantLabelWords.any { it in lowerLabel }) return true
        val isSystem = appInfo?.let { (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0 } ?: true
        return !isSystem
    }

    private fun priority(app: LaunchableApp): Int {
        val lowerLabel = app.label.lowercase()
        if (app.packageName in importantPackages) return 0
        if (importantLabelWords.any { it in lowerLabel }) return 1
        return 2
    }

    private fun aliasFromLabel(label: String): String {
        val alias = label
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return alias.ifBlank { "app" }
    }

    private fun uniquifyAliases(apps: List<LaunchableApp>): List<LaunchableApp> {
        val counts = mutableMapOf<String, Int>()
        return apps.map { app ->
            val nextCount = (counts[app.alias] ?: 0) + 1
            counts[app.alias] = nextCount
            if (nextCount == 1) {
                app
            } else {
                app.copy(alias = "${app.alias}_$nextCount")
            }
        }
    }
}
