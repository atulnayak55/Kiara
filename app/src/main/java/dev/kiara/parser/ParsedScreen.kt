package dev.kiara.parser

import android.graphics.Rect

data class SystemNode(
    val id: Int,
    val role: String,
    val label: String?,
    val text: String?,
    val contentDescription: String?,
    val packageName: String?,
    val className: String,
    val resourceId: String?,
    val bounds: Rect,
    val clickable: Boolean,
    val scrollable: Boolean,
    val longClickable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val selected: Boolean,
    val focused: Boolean,
    val enabled: Boolean,
) {
    fun toLlmJson(): String {
        val compactLabel = label?.compactForLlm()
        val compactText = text?.compactForLlm()
        val compactDesc = contentDescription?.compactForLlm()
        val fields = buildList {
            add("\"id\": $id")
            add("\"role\": ${json(role)}")
            compactLabel?.let { add("\"label\": ${json(it)}") }
            // skip text if it duplicates label
            compactText?.takeIf { it != compactLabel }?.let { add("\"text\": ${json(it)}") }
            // skip content_desc if it duplicates label or text
            compactDesc?.takeIf { it != compactLabel && it != compactText }?.let { add("\"desc\": ${json(it)}") }
            resourceId?.takeIf { it.isNotBlank() }?.let {
                add("\"res\": ${json(it)}")
            }
            if (checked) add("\"checked\": true")
            if (selected) add("\"selected\": true")
            if (focused) add("\"focused\": true")
            if (!enabled) add("\"disabled\": true")
        }
        return fields.joinToString(prefix = "{", separator = ", ", postfix = "}")
    }

    fun toSystemJson(): String {
        val flags = buildList {
            if (clickable) add("clickable")
            if (scrollable) add("scrollable")
            if (longClickable) add("long_clickable")
            if (checkable) add("checkable")
            if (checked) add("checked")
            if (selected) add("selected")
            if (focused) add("focused")
            if (!enabled) add("disabled")
        }
        return buildString {
            append("{")
            append("\"id\": $id, ")
            append("\"role\": ${json(role)}, ")
            append("\"label\": ${jsonOrNull(label)}, ")
            append("\"text\": ${jsonOrNull(text)}, ")
            append("\"content_desc\": ${jsonOrNull(contentDescription)}, ")
            append("\"package\": ${jsonOrNull(packageName)}, ")
            append("\"class\": ${json(className)}, ")
            append("\"resource_id\": ${jsonOrNull(resourceId)}, ")
            append("\"bounds\": [${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}], ")
            append("\"center\": [${bounds.centerX()},${bounds.centerY()}], ")
            append("\"flags\": ${jsonArray(flags)}")
            append("}")
        }
    }
}

data class ParsedScreen(
    val packageName: String?,
    val rotation: Int,
    val nodes: List<SystemNode>,
) {
    val byId: Map<Int, SystemNode> = nodes.associateBy { it.id }

    fun toLlmJson(): String = buildString {
        appendLine("{")
        appendLine("  \"package\": ${jsonOrNull(packageName)},")
        if (rotation != 0) {
            appendLine("  \"rotation\": $rotation,")
        }
        appendLine("  \"nodes\": [")
        nodes.forEachIndexed { index, node ->
            append("    ")
            append(node.toLlmJson())
            if (index != nodes.lastIndex) append(",")
            appendLine()
        }
        appendLine("  ]")
        append("}")
    }

    fun toSystemJson(): String = buildString {
        appendLine("{")
        appendLine("  \"package\": ${jsonOrNull(packageName)},")
        appendLine("  \"rotation\": $rotation,")
        appendLine("  \"nodes\": [")
        nodes.forEachIndexed { index, node ->
            append("    ")
            append(node.toSystemJson())
            if (index != nodes.lastIndex) append(",")
            appendLine()
        }
        appendLine("  ]")
        append("}")
    }
}

internal fun jsonOrNull(value: String?): String = value?.takeIf { it.isNotBlank() }?.let(::json) ?: "null"

internal fun json(value: String): String = buildString {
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

internal fun jsonArray(values: List<String>): String = values.joinToString(prefix = "[", postfix = "]") { json(it) }

private const val MAX_LLM_TEXT_CHARS = 80

private fun String.compactForLlm(): String? {
    val cleaned = trim()
    if (cleaned.isBlank()) return null
    if (cleaned.length <= MAX_LLM_TEXT_CHARS) return cleaned
    return cleaned.take(MAX_LLM_TEXT_CHARS - 3).trimEnd() + "..."
}
