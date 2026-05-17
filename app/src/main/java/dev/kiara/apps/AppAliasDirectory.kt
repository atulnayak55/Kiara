package dev.kiara.apps

import android.content.Context
import org.json.JSONArray

data class AppAliasEntry(
    val action: String,
    val aliases: List<String>,
    val packages: List<String>,
)

object AppAliasDirectory {
    private const val ASSET_NAME = "kiara_app_aliases.json"

    fun resolveActionExact(context: Context, action: String): String? {
        val normalized = action.trim().lowercase()
        val entry = load(context).firstOrNull { it.action == normalized } ?: return null
        return entry.packages.firstOrNull { packageName ->
            context.packageManager.getLaunchIntentForPackage(packageName) != null
        }
    }

    fun getAliasesForAction(context: Context, action: String): List<String> {
        val normalized = action.trim().lowercase()
        val entry = load(context).firstOrNull { it.action == normalized } ?: return emptyList()
        return entry.aliases
    }

    fun resolveAlias(context: Context, appRef: String): String? {
        val normalized = appRef.trim().lowercase()
        val entry = load(context).firstOrNull { candidate ->
            candidate.action.removePrefix("open_") == normalized ||
                normalized in candidate.aliases
        } ?: return null
        return entry.packages.firstOrNull { packageName ->
            context.packageManager.getLaunchIntentForPackage(packageName) != null
        }
    }

    fun prompt(): String {
        return """
            Common app shortcuts:
            open_instagram, open_whatsapp, open_gmail, open_maps, open_messages, open_phone, open_contacts, open_telegram, open_chrome, open_youtube, open_camera, open_calendar.
        """.trimIndent()
    }

    private fun load(context: Context): List<AppAliasEntry> {
        val raw = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        val array = JSONArray(raw)
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val action = item.optString("action").trim().lowercase()
                if (!action.startsWith("open_")) continue
                val aliases = item.optJSONArray("aliases").toStringList(lowercase = true)
                val packages = item.optJSONArray("packages").toStringList(lowercase = false)
                if (packages.isEmpty()) continue
                add(AppAliasEntry(action = action, aliases = aliases, packages = packages))
            }
        }
    }

    private fun JSONArray?.toStringList(lowercase: Boolean): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                val value = optString(index).trim()
                if (value.isNotBlank()) add(if (lowercase) value.lowercase() else value)
            }
        }
    }
}
