package dev.kiara.agent

data class AgentAction(
    val id: Int?,
    val action: String?,
    val reason: String? = null,
    val verify: String? = null,
    val userMessage: String? = null,
    val packageName: String? = null,
    val appName: String? = null,
    val name: String? = null,
    val event: String? = null,
    val task: String? = null,
    val x: Float? = null,
    val y: Float? = null,
    val text: String? = null,
    val time: String? = null,
) {
    fun toJson(): String {
        val fields = mutableListOf<String>()
        fields += if (action == null) {
            """"action":null"""
        } else {
            """"action":${json(action)}"""
        }
        id?.let { fields += """"id":$it""" }
        packageName?.let { fields += """"package":${json(it)}""" }
        appName?.let { fields += """"app":${json(it)}""" }
        name?.let { fields += """"name":${json(it)}""" }
        event?.let { fields += """"event":${json(it)}""" }
        task?.let { fields += """"task":${json(it)}""" }
        x?.let { fields += """"x":$it""" }
        y?.let { fields += """"y":$it""" }
        text?.let { fields += """"text":${json(it)}""" }
        time?.let { fields += """"time":${json(it)}""" }
        userMessage?.let { fields += """"message":${json(it)}""" }
        return fields.joinToString(prefix = "{", separator = ",", postfix = "}")
    }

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

object AgentActionParser {
    private val idPattern = Regex(""""id"\s*:\s*(\d+)""")
    private val nullActionPattern = Regex(""""action"\s*:\s*null""")
    private val actionPattern = Regex(""""action"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val reasonPattern = Regex(""""reason"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val verifyPattern = Regex(""""verify"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val userMessagePattern = Regex(""""user_?message"\s*:\s*"((?:[^"\\]|\\.)*)"""", RegexOption.IGNORE_CASE)
    private val messagePattern = Regex(""""message"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val packagePattern = Regex(""""package"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val appPattern = Regex(""""app"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val namePattern = Regex(""""name"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val eventPattern = Regex(""""event"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val taskPattern = Regex(""""task"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val xPattern = Regex(""""x"\s*:\s*([0-9]*\.?[0-9]+)""")
    private val yPattern = Regex(""""y"\s*:\s*([0-9]*\.?[0-9]+)""")
    private val textPattern = Regex(""""text"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val timePattern = Regex(""""time"\s*:\s*"((?:[^"\\]|\\.)*)"""")

    fun parse(raw: String): AgentAction? {
        val jsonLike = raw.substringAfter("{", missingDelimiterValue = raw)
            .substringBeforeLast("}", missingDelimiterValue = raw)
            .let { "{$it}" }
        if (nullActionPattern.containsMatchIn(jsonLike)) {
            return AgentAction(
                id = null,
                action = null,
                reason = reasonPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString(),
                verify = verifyPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString(),
                userMessage = userMessagePattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString(),
                time = timePattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString(),
            )
        }
        val id = idPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val action = actionPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()?.lowercase()
        val reason = reasonPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        val verify = verifyPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        val userMessage = userMessagePattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
            ?: messagePattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        if (action == "null") {
            return AgentAction(id = id, action = null, reason = reason, verify = verify, userMessage = userMessage)
        }
        val packageName = packagePattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        val appName = appPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        val name = namePattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        val event = eventPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        val task = taskPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        val x = xPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        val y = yPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        val text = textPattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        val time = timePattern.find(jsonLike)?.groupValues?.getOrNull(1)?.unescapeJsonString()
        if (action.isNullOrBlank()) return null
        return AgentAction(
            id = id,
            action = action,
            reason = reason,
            verify = verify,
            userMessage = userMessage,
            packageName = packageName,
            appName = appName,
            name = name,
            event = event,
            task = task,
            x = x,
            y = y,
            text = text,
            time = time,
        )
    }

    private fun String.unescapeJsonString(): String {
        return buildString {
            var escaping = false
            this@unescapeJsonString.forEach { char ->
                if (escaping) {
                    append(
                        when (char) {
                            '"' -> '"'
                            '\\' -> '\\'
                            '/' -> '/'
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            'b' -> '\b'
                            else -> char
                        }
                    )
                    escaping = false
                } else if (char == '\\') {
                    escaping = true
                } else {
                    append(char)
                }
            }
            if (escaping) append('\\')
        }
    }
}
