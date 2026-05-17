package dev.kiara.users

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class UserProfile(
    val name: String,
    val contactSaved: String,
    val instagram: String,
    val email: String,
) {
    fun toJsonObject(): JSONObject {
        return JSONObject()
            .put("name", name)
            .put("contact_saved", contactSaved)
            .put("instagram", instagram)
            .put("email", email)
    }
}

object UserDirectory {
    private const val FILE_NAME = "kiara_users.json"

    fun add(context: Context, profile: UserProfile) {
        val profiles = load(context).toMutableList()
        profiles += profile
        save(context, profiles)
    }

    fun promptFor(context: Context, name: String): String {
        val query = name.trim()
        if (query.isBlank()) return "No user name was provided."

        val matches = load(context).filter { profile ->
            profile.name.equals(query, ignoreCase = true) ||
                profile.name.contains(query, ignoreCase = true)
        }

        if (matches.isEmpty()) {
            return JSONObject()
                .put("query", query)
                .put("matches", JSONArray())
                .put("fallback", "No saved profile matched. Use the original name with normal app search/contact lookup.")
                .toString()
        }

        val array = JSONArray()
        matches.take(5).forEach { profile ->
            array.put(profile.toJsonObject())
        }
        return JSONObject()
            .put("query", query)
            .put("matches", array)
            .toString()
    }

    fun load(context: Context): List<UserProfile> {
        val file = file(context)
        if (!file.exists()) return emptyList()
        val raw = file.readText()
        if (raw.isBlank()) return emptyList()
        val array = JSONArray(raw)
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("name").trim()
                if (name.isBlank()) continue
                add(
                    UserProfile(
                        name = name,
                        contactSaved = item.optString("contact_saved").trim(),
                        instagram = item.optString("instagram").trim(),
                        email = item.optString("email").trim(),
                    )
                )
            }
        }
    }

    private fun save(context: Context, profiles: List<UserProfile>) {
        val array = JSONArray()
        profiles.forEach { profile -> array.put(profile.toJsonObject()) }
        file(context).writeText(array.toString(2))
    }

    private fun file(context: Context): File = File(context.filesDir, FILE_NAME)
}
