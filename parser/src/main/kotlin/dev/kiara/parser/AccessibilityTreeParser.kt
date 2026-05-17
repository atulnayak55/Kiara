package dev.kiara.parser

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

data class Bounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val area: Int get() = width.coerceAtLeast(0) * height.coerceAtLeast(0)

    fun toJson(): String = "[$left,$top,$right,$bottom]"
}

data class RawNode(
    val text: String,
    val contentDescription: String,
    val resourceId: String,
    val className: String,
    val packageName: String,
    val bounds: Bounds?,
    val clickable: Boolean,
    val enabled: Boolean,
    val focusable: Boolean,
    val focused: Boolean,
    val scrollable: Boolean,
    val longClickable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val selected: Boolean,
    val password: Boolean,
    val hint: String,
    val fieldContext: String? = null,
    val children: List<RawNode>,
) {
    val label: String
        get() = firstNonBlank(text, contentDescription, hint)

    val hasUsefulText: Boolean
        get() = text.isNotBlank() || contentDescription.isNotBlank() || hint.isNotBlank()

    val interactive: Boolean
        get() = clickable || scrollable || longClickable || checkable || focusable
}

data class SemanticNode(
    val id: Int,
    val role: String,
    val label: String?,
    val text: String?,
    val contentDescription: String?,
    val resourceId: String?,
    val className: String,
    val packageName: String,
    val bounds: Bounds,
    val center: Pair<Int, Int>,
    val clickable: Boolean,
    val scrollable: Boolean,
    val longClickable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val selected: Boolean,
    val focused: Boolean,
    val enabled: Boolean,
    val childrenText: List<String>,
) {
    fun toLlmJson(indent: String = "    "): String {
        val fields = buildList {
            add("\"id\": $id")
            add("\"role\": ${json(role)}")
            label?.compactForLlm()?.let { add("\"label\": ${json(it)}") }
            llmText()?.compactForLlm()?.let { add("\"text\": ${json(it)}") }
            contentDescription?.compactForLlm()?.let { add("\"content_desc\": ${json(it)}") }
            resourceId?.takeIf { it.isNotBlank() }?.let { add("\"res\": ${json(it)}") }
            
            // Add critical state flags for LLM decision making
            if (checked) add("\"checked\": true")
            if (selected) add("\"selected\": true")
            if (focused) add("\"focused\": true")
            if (!enabled) add("\"disabled\": true")
        }

        return fields.joinToString(
            prefix = "${indent}{",
            separator = ", ",
            postfix = "}",
        )
    }

    fun toSystemJson(indent: String = "    "): String {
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
            appendLine("${indent}{")
            appendLine("$indent  \"id\": $id,")
            appendLine("$indent  \"role\": ${json(role)},")
            appendLine("$indent  \"label\": ${jsonOrNull(label)},")
            appendLine("$indent  \"text\": ${jsonOrNull(text)},")
            appendLine("$indent  \"content_desc\": ${jsonOrNull(contentDescription)},")
            appendLine("$indent  \"resource_id\": ${jsonOrNull(resourceId)},")
            appendLine("$indent  \"class\": ${json(className)},")
            appendLine("$indent  \"package\": ${json(packageName)},")
            appendLine("$indent  \"bounds\": ${bounds.toJson()},")
            appendLine("$indent  \"center\": [${center.first},${center.second}],")
            appendLine("$indent  \"flags\": ${jsonArray(flags)},")
            appendLine("$indent  \"children_text\": ${jsonArray(childrenText)}")
            append("$indent}")
        }
    }

    private fun llmText(): String? {
        if (!text.isNullOrBlank()) return text
        if (childrenText.isEmpty()) return null
        if (!clickable && !scrollable && !longClickable && !checkable) return null
        return childrenText.joinToString(" | ")
    }
}

data class StructuredScreen(
    val packageName: String?,
    val rotation: String?,
    val width: Int?,
    val height: Int?,
    val nodes: List<SemanticNode>,
) {
    fun toJson(): String = buildString {
        appendLine("{")
        appendLine("  \"package\": ${jsonOrNull(packageName)},")
        if (!rotation.isNullOrBlank() && rotation != "0") {
            appendLine("  \"rotation\": ${json(rotation)},")
        }
        appendLine("  \"nodes\": [")
        nodes.forEachIndexed { index, node ->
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
        appendLine("  \"rotation\": ${jsonOrNull(rotation)},")
        appendLine("  \"screen\": {\"width\": ${width ?: "null"}, \"height\": ${height ?: "null"}},")
        appendLine("  \"nodes\": [")
        nodes.forEachIndexed { index, node ->
            append(node.toSystemJson())
            if (index != nodes.lastIndex) append(",")
            appendLine()
        }
        appendLine("  ]")
        append("}")
    }
}

class AccessibilityTreeParser(
    private val config: ParserConfig = ParserConfig(),
) {
    fun parseXml(file: File): StructuredScreen {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isIgnoringComments = true
            isCoalescing = true
        }
        val document = factory.newDocumentBuilder().parse(file)
        val hierarchy = document.documentElement
        val rootElement = hierarchy.childElements().firstOrNull { it.tagName == "node" }
            ?: error("No root <node> found")
        val rawRoot = parseNode(rootElement)
        val annotatedRoot = rawRoot.withFieldContext()
        val rootBounds = rawRoot.bounds
        val statusBarBottom = estimateStatusBarBottom(rawRoot)
        val kept = mutableListOf<RawNode>()

        fun visit(node: RawNode, suppressPassiveDescendants: Boolean = false) {
            val shouldKeep = shouldKeep(node, rootBounds, statusBarBottom, suppressPassiveDescendants)
            if (shouldKeep) {
                kept += node
            }
            val suppressChildren = suppressPassiveDescendants || node.absorbsChildText()
            node.children.forEach { child -> visit(child, suppressChildren) }
        }

        visit(annotatedRoot)
        val nodes = capForLlm(kept).mapIndexed { index, node ->
            node.toSemanticNode(index + 1)
        }
        return StructuredScreen(
            packageName = rawRoot.packageName.takeIf { it.isNotBlank() },
            rotation = hierarchy.attr("rotation").takeIf { it.isNotBlank() },
            width = rootBounds?.right,
            height = rootBounds?.bottom,
            nodes = nodes,
        )
    }

    private fun capForLlm(nodes: List<RawNode>): List<RawNode> {
        if (nodes.size <= config.maxLlmNodes) return nodes
        val selectedIndexes = nodes
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<RawNode>> { it.value.llmPriority() }
                    .thenBy { it.index }
            )
            .take(config.maxLlmNodes)
            .map { it.index }
            .toSet()

        return nodes.filterIndexed { index, _ -> index in selectedIndexes }
    }

    private fun parseNode(element: Element): RawNode {
        return RawNode(
            text = element.attr("text").cleanText(),
            contentDescription = element.attr("content-desc").cleanText(),
            resourceId = element.attr("resource-id").cleanText(),
            className = element.attr("class").cleanText(),
            packageName = element.attr("package").cleanText(),
            bounds = BoundsParser.parse(element.attr("bounds")),
            clickable = element.boolAttr("clickable"),
            enabled = element.boolAttr("enabled"),
            focusable = element.boolAttr("focusable"),
            focused = element.boolAttr("focused"),
            scrollable = element.boolAttr("scrollable"),
            longClickable = element.boolAttr("long-clickable"),
            checkable = element.boolAttr("checkable"),
            checked = element.boolAttr("checked"),
            selected = element.boolAttr("selected"),
            password = element.boolAttr("password"),
            hint = element.attr("hint").cleanText(),
            children = element.childElements().filter { it.tagName == "node" }.map(::parseNode),
        )
    }

    private fun shouldKeep(
        node: RawNode,
        rootBounds: Bounds?,
        statusBarBottom: Int,
        suppressPassiveText: Boolean,
    ): Boolean {
        val bounds = node.bounds ?: return false
        if (node.password) return false
        if (bounds.area <= 0) return false
        if (bounds.bottom <= statusBarBottom) return false
        if (isFullScreenLayout(node, rootBounds)) return false
        if (isPureLayout(node)) return false
        if (node.clickable || node.scrollable || node.longClickable || node.checkable) return true
        if (suppressPassiveText) return false
        if (node.hasUsefulText && !isDecorativeImage(node)) return true
        return false
    }

    private fun RawNode.absorbsChildText(): Boolean {
        return (clickable || scrollable || longClickable || checkable) &&
            children.any { it.visibleTextLeaves().isNotEmpty() }
    }

    private fun isPureLayout(node: RawNode): Boolean {
        if (node.hasUsefulText || node.interactive) return false
        return node.className in config.layoutClasses ||
            config.layoutClassSuffixes.any { node.className.endsWith(it) }
    }

    private fun isFullScreenLayout(node: RawNode, rootBounds: Bounds?): Boolean {
        val bounds = node.bounds ?: return false
        return rootBounds != null &&
            bounds.left == rootBounds.left &&
            bounds.top == rootBounds.top &&
            bounds.right == rootBounds.right &&
            bounds.bottom == rootBounds.bottom &&
            !node.hasUsefulText &&
            !node.clickable &&
            !node.scrollable
    }

    private fun isDecorativeImage(node: RawNode): Boolean {
        return node.className.endsWith("ImageView") &&
            node.text.isBlank() &&
            node.contentDescription.isBlank() &&
            !node.clickable &&
            !node.longClickable
    }

    private fun estimateStatusBarBottom(root: RawNode): Int {
        val rootTop = root.bounds?.top ?: 0
        val nonSystemTop = root.flatten()
            .asSequence()
            .filter { it.packageName != "com.android.systemui" }
            .mapNotNull { it.bounds?.top }
            .filter { it > rootTop }
            .minOrNull()
        return minOf(config.maxStatusBarBottom, nonSystemTop ?: config.defaultStatusBarBottom)
    }

    private fun RawNode.toSemanticNode(id: Int): SemanticNode {
        val bounds = requireNotNull(bounds)
        val childText = children
            .flatMap { it.visibleTextLeaves() }
            .distinct()
            .filter { it != label }
            .take(if (scrollable) config.maxScrollableChildrenText else config.maxChildrenText)
        val nodeLabel = fieldContext
            .takeIf { className.endsWith("EditText") && !it.isNullOrBlank() }
            ?: label.takeIf { it.isNotBlank() }

        return SemanticNode(
            id = id,
            role = inferRole(),
            label = nodeLabel,
            text = text.takeIf { it.isNotBlank() },
            contentDescription = contentDescription.takeIf { it.isNotBlank() },
            resourceId = resourceId.takeIf { it.isNotBlank() },
            className = className,
            packageName = packageName,
            bounds = bounds,
            center = bounds.centerX to bounds.centerY,
            clickable = clickable,
            scrollable = scrollable,
            longClickable = longClickable,
            checkable = checkable,
            checked = checked,
            selected = selected,
            focused = focused,
            enabled = enabled,
            childrenText = childText,
        )
    }

    private fun RawNode.inferRole(): String = when {
        scrollable -> "list"
        className.endsWith("EditText") -> "input"
        className.endsWith("Button") || clickable -> "button"
        checkable -> "toggle"
        className.endsWith("TextView") -> "text"
        className.endsWith("ImageView") -> "image"
        else -> className.substringAfterLast('.').ifBlank { "node" }.lowercase()
    }

    private fun RawNode.withFieldContext(inherited: String? = null): RawNode {
        val localContext = fieldLabelFromChildren() ?: fieldLabelFromResourceId() ?: inherited
        return copy(
            fieldContext = fieldContext ?: localContext.takeIf { className.endsWith("EditText") && label.isBlank() },
            children = children.map { child -> child.withFieldContext(localContext) },
        )
    }

    private fun RawNode.fieldLabelFromChildren(): String? {
        return children
            .asSequence()
            .mapNotNull { child -> child.label.takeIf { it.isLikelyFieldLabel() } }
            .firstOrNull()
    }

    private fun RawNode.fieldLabelFromResourceId(): String? {
        val res = resourceId.lowercase()
        return when {
            "peoplekit" in res && "_to" in res -> "To"
            "peoplekit" in res && "_cc" in res -> "Cc"
            "peoplekit" in res && "_bcc" in res -> "Bcc"
            "subject" in res -> "Subject"
            "body" in res || res.endsWith(":id/editor") || res == "editor" -> "Compose email"
            else -> null
        }
    }

    private fun RawNode.llmPriority(): Int {
        val childText = children
            .flatMap { it.visibleTextLeaves() }
            .take(4)
            .joinToString(" ")
        val searchable = listOf(label, text, contentDescription, hint, resourceId, className, childText)
            .joinToString(" ")
            .lowercase()
        var score = 0
        if (focused) score += 100
        if (className.endsWith("EditText")) score += 95
        if (
            searchable.containsAny(
                "search",
                "find",
                "compose",
                "send",
                "done",
                "next",
                "request",
                "new message",
                "message",
                "filter",
                "ask",
                "meta ai",
            )
        ) {
            score += 90
        }
        if (clickable) score += 60
        if (checkable || longClickable) score += 45
        if (hasUsefulText) score += 30
        if (scrollable) score += 20
        if (!enabled) score -= 50
        if ((bounds?.top ?: 0) <= 240) score += 10
        score -= ((bounds?.top ?: 0) / 100).coerceAtMost(20)
        return score
    }

    private fun String.containsAny(vararg needles: String): Boolean {
        return needles.any { contains(it) }
    }

    private fun RawNode.visibleTextLeaves(): List<String> {
        val own = listOf(text, contentDescription, hint).filter { it.isNotBlank() }
        return own + children.flatMap { it.visibleTextLeaves() }
    }

    private fun RawNode.flatten(): List<RawNode> = listOf(this) + children.flatMap { it.flatten() }
}

data class ParserConfig(
    val defaultStatusBarBottom: Int = 96,
    val maxStatusBarBottom: Int = 180,
    val maxChildrenText: Int = 8,
    val maxScrollableChildrenText: Int = 2,
    val maxLlmNodes: Int = 20,
    val layoutClasses: Set<String> = setOf(
        "android.widget.FrameLayout",
        "android.widget.LinearLayout",
        "android.view.ViewGroup",
        "android.view.View",
        "androidx.appcompat.widget.LinearLayoutCompat",
    ),
    val layoutClassSuffixes: Set<String> = setOf(
        "Layout",
        "ViewGroup",
        "ComposeView",
    ),
)

object BoundsParser {
    private val pattern = Regex("""\[(\d+),(\d+)]\[(\d+),(\d+)]""")

    fun parse(raw: String): Bounds? {
        val match = pattern.matchEntire(raw) ?: return null
        val (left, top, right, bottom) = match.destructured
        return Bounds(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
    }
}

private fun Element.attr(name: String): String = getAttribute(name) ?: ""

private fun Element.boolAttr(name: String): Boolean = attr(name) == "true"

private fun Element.childElements(): List<Element> {
    val result = mutableListOf<Element>()
    val children = childNodes
    for (index in 0 until children.length) {
        val child = children.item(index)
        if (child.nodeType == Node.ELEMENT_NODE) {
            result += child as Element
        }
    }
    return result
}

private fun String.cleanText(): String = trim().replace(Regex("\\s+"), " ")

private fun firstNonBlank(vararg values: String): String = values.firstOrNull { it.isNotBlank() } ?: ""

private fun String.isLikelyFieldLabel(): Boolean = this in setOf("To", "Cc", "Bcc", "From", "Subject")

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

private fun jsonArray(values: List<String>): String = values.joinToString(prefix = "[", postfix = "]") { json(it) }

private const val MAX_LLM_TEXT_CHARS = 80

private fun String.compactForLlm(): String? {
    val cleaned = trim()
    if (cleaned.isBlank()) return null
    if (cleaned.length <= MAX_LLM_TEXT_CHARS) return cleaned
    return cleaned.take(MAX_LLM_TEXT_CHARS - 3).trimEnd() + "..."
}
