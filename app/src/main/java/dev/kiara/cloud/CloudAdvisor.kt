package dev.kiara.cloud

import dev.kiara.KiaraLog
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class CloudAdvisor(
    private val baseUrl: String,
) {
    fun advise(
        goal: String,
        screenJson: String,
        packageName: String?,
        previousActions: List<String>,
        appInventory: String?,
        userProfile: String?,
        appGuide: String? = null,
    ): String {
        val endpoint = URL("${baseUrl.trimEnd('/')}/advise")
        val payload = buildJsonObject(
            "goal" to json(goal),
            "screen_json" to json(screenJson),
            "package_name" to jsonOrNull(packageName),
            "previous_actions" to jsonArray(previousActions),
            "app_inventory" to jsonOrNull(appInventory),
            "user_profile" to jsonOrNull(userProfile),
            "app_guide" to jsonOrNull(appGuide),
        )
        KiaraLog.d("cloud.request", "url=$endpoint bytes=${payload.length}")

        val connection = endpoint.openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 90_000
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.outputStream.use { stream ->
                stream.write(payload.toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode
            val body = readBody(connection, status)
            KiaraLog.d("cloud.response", "status=$status body=$body")
            if (status !in 200..299) {
                "ERROR: cloud advisor status=$status body=$body"
            } else {
                body
            }
        } catch (error: Exception) {
            KiaraLog.e("cloud.error", error.message ?: "Cloud advisor failed", error)
            "ERROR: cloud advisor failed: ${error.message}"
        } finally {
            connection.disconnect()
        }
    }

    private fun readBody(connection: HttpURLConnection, status: Int): String {
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            reader.readText()
        }
    }

    private fun buildJsonObject(vararg fields: Pair<String, String>): String {
        return fields.joinToString(prefix = "{", separator = ",", postfix = "}") { (key, value) ->
            "${json(key)}:$value"
        }
    }

    private fun jsonArray(values: List<String>): String {
        return values.joinToString(prefix = "[", separator = ",", postfix = "]") { json(it) }
    }

    private fun jsonOrNull(value: String?): String = value?.takeIf { it.isNotBlank() }?.let(::json) ?: "null"

    private fun json(value: String): String = buildString {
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
