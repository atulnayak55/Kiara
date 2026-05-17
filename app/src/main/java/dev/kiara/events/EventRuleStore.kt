package dev.kiara.events

import android.content.Context
import dev.kiara.users.UserDirectory
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class EventRule(
    val id: String,
    val event: String,
    val name: String,
    val task: String,
    val aliases: List<String>,
    val createdAtMillis: Long,
)

object EventRuleStore {
    private const val PREFS_NAME = "kiara_event_rules"
    private const val KEY_RULES = "rules"

    private val messagePackages = setOf(
        "com.whatsapp",
        "com.instagram.android",
        "org.telegram.messenger",
        "org.thunderdog.challegram",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.facebook.orca",
        "com.google.android.gm",
    )

    @Synchronized
    fun createMessageRule(context: Context, name: String, task: String): CreateRuleResult {
        val cleanName = name.trim()
        val cleanTask = task.trim()
        if (cleanName.isBlank()) return CreateRuleResult(error = "create_rule missing name.")
        if (cleanTask.isBlank()) return CreateRuleResult(error = "create_rule missing task.")

        val aliases = aliasesFor(context, cleanName)
        val rule = EventRule(
            id = UUID.randomUUID().toString(),
            event = "message",
            name = cleanName,
            task = cleanTask,
            aliases = aliases,
            createdAtMillis = System.currentTimeMillis(),
        )
        val rules = load(context).toMutableList()
        rules += rule
        save(context, rules)
        return CreateRuleResult(rule = rule)
    }

    @Synchronized
    fun consumeMatchingNotification(
        context: Context,
        packageName: String,
        title: String,
        text: String,
    ): EventRule? {
        if (packageName !in messagePackages) return null
        val haystack = "$title $text".lowercase()
        val rules = load(context)
        val matched = rules.firstOrNull { rule ->
            rule.event == "message" &&
                rule.aliases.any { alias ->
                    val value = alias.lowercase()
                    value.isNotBlank() && haystack.contains(value)
                }
        } ?: return null
        save(context, rules.filterNot { it.id == matched.id })
        return matched
    }

    fun describe(rule: EventRule): String {
        return "Created one-time message rule for ${rule.name}: ${rule.task}. Matches: ${rule.aliases.joinToString()}"
    }

    private fun aliasesFor(context: Context, name: String): List<String> {
        val direct = mutableListOf(name)
        UserDirectory.load(context)
            .filter { profile ->
                profile.name.equals(name, ignoreCase = true) ||
                    profile.name.contains(name, ignoreCase = true)
            }
            .forEach { profile ->
                direct += profile.name
                direct += profile.contactSaved
                direct += profile.instagram
                direct += profile.email
            }
        return direct
            .map { it.trim().trimStart('@') }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(12)
    }

    private fun load(context: Context): List<EventRule> {
        val raw = prefs(context).getString(KEY_RULES, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val event = item.optString("event").takeIf { it.isNotBlank() } ?: continue
                val name = item.optString("name").takeIf { it.isNotBlank() } ?: continue
                val task = item.optString("task").takeIf { it.isNotBlank() } ?: continue
                val aliasesArray = item.optJSONArray("aliases") ?: JSONArray()
                val aliases = buildList {
                    for (aliasIndex in 0 until aliasesArray.length()) {
                        aliasesArray.optString(aliasIndex).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
                add(
                    EventRule(
                        id = id,
                        event = event,
                        name = name,
                        task = task,
                        aliases = aliases,
                        createdAtMillis = item.optLong("created_at_millis", 0L),
                    )
                )
            }
        }
    }

    private fun save(context: Context, rules: List<EventRule>) {
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(
                JSONObject()
                    .put("id", rule.id)
                    .put("event", rule.event)
                    .put("name", rule.name)
                    .put("task", rule.task)
                    .put("aliases", JSONArray(rule.aliases))
                    .put("created_at_millis", rule.createdAtMillis),
            )
        }
        prefs(context).edit().putString(KEY_RULES, array.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

data class CreateRuleResult(
    val rule: EventRule? = null,
    val error: String? = null,
)
