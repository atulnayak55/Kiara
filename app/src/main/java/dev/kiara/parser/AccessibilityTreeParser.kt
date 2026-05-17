package dev.kiara.parser

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

class AccessibilityTreeParser {
    fun parse(root: AccessibilityNodeInfo?, rotation: Int = 0): ParsedScreen {
        if (root == null) {
            return ParsedScreen(packageName = null, rotation = rotation, nodes = emptyList())
        }

        val candidates = mutableListOf<NodeCandidate>()
        val rootCandidate = collect(root, candidates)
        val annotatedRoot = rootCandidate.withFieldContext()

        val statusBarBottom = estimateStatusBarBottom(candidates)
        val kept = mutableListOf<NodeCandidate>()

        fun visit(candidate: NodeCandidate, suppressPassiveText: Boolean = false) {
            val keep = shouldKeep(candidate, statusBarBottom, suppressPassiveText)
            if (keep) {
                kept += candidate
            }
            val suppressChildren = suppressPassiveText || candidate.absorbsChildText()
            candidate.children.forEach { child -> visit(child, suppressChildren) }
        }

        visit(annotatedRoot)
        if (kept.isEmpty()) {
            visitRelaxed(annotatedRoot, kept)
        }
        val nodes = capForLlm(kept).mapIndexed { index, candidate ->
            candidate.toSystemNode(id = index + 1)
        }
        return ParsedScreen(
            packageName = root.packageName?.toString(),
            rotation = rotation,
            nodes = nodes,
        )
    }

    private fun visitRelaxed(candidate: NodeCandidate, kept: MutableList<NodeCandidate>) {
        if (shouldKeepRelaxed(candidate)) {
            kept += candidate
        }
        candidate.children.forEach { child -> visitRelaxed(child, kept) }
    }

    private fun capForLlm(candidates: List<NodeCandidate>): List<NodeCandidate> {
        if (candidates.size <= MAX_LLM_NODES) return candidates
        val indexed = candidates.withIndex().toList()
        val selectedIndexes = indexed
            .sortedWith(
                compareByDescending<IndexedValue<NodeCandidate>> { it.value.llmPriority() }
                    .thenBy { it.index }
            )
            .take(MAX_LLM_NODES)
            .map { it.index }
            .toSet()
        return indexed
            .filter { it.index in selectedIndexes }
            .map { it.value }
    }

    private fun collect(node: AccessibilityNodeInfo, sink: MutableList<NodeCandidate>): NodeCandidate {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val candidate = NodeCandidate(
            text = node.text?.toString().cleanText(),
            contentDescription = node.contentDescription?.toString().cleanText(),
            resourceId = node.viewIdResourceName?.cleanText(),
            className = node.className?.toString().orEmpty(),
            packageName = node.packageName?.toString(),
            bounds = bounds,
            clickable = node.isClickable,
            enabled = node.isEnabled,
            focusable = node.isFocusable,
            focused = node.isFocused,
            scrollable = node.isScrollable,
            longClickable = node.isLongClickable,
            checkable = node.isCheckable,
            checked = node.isChecked,
            selected = node.isSelected,
            password = node.isPassword,
            children = buildList {
                for (index in 0 until node.childCount) {
                    node.getChild(index)?.let { child ->
                        // collect() copies the child into immutable NodeCandidate data before recycling it.
                        add(collect(child, sink))
                        child.recycle()
                    }
                }
            },
        )
        sink += candidate
        return candidate
    }

    private fun shouldKeep(
        node: NodeCandidate,
        statusBarBottom: Int,
        suppressPassiveText: Boolean,
    ): Boolean {
        if (node.password) return false
        if (node.bounds.isEmpty) return false
        if (node.bounds.bottom <= statusBarBottom) return false
        if (isFullScreenLayout(node)) return false
        if (isPureLayout(node)) return false
        if (node.clickable || node.scrollable || node.longClickable || node.checkable) return true
        if (suppressPassiveText) return false
        return node.hasUsefulText && !isDecorativeImage(node)
    }

    private fun shouldKeepRelaxed(node: NodeCandidate): Boolean {
        if (node.password) return false
        if (node.bounds.isEmpty) return false
        if (isFullScreenLayout(node)) return false
        if (node.interactive || node.hasUsefulText) return true
        return false
    }

    private fun isFullScreenLayout(node: NodeCandidate): Boolean {
        return node.bounds.left == 0 &&
            node.bounds.top == 0 &&
            node.bounds.width() >= 720 &&
            node.bounds.height() >= 1200 &&
            !node.hasUsefulText &&
            !node.clickable &&
            !node.scrollable
    }

    private fun isPureLayout(node: NodeCandidate): Boolean {
        if (node.hasUsefulText || node.interactive) return false
        return node.className in layoutClasses || layoutClassSuffixes.any { node.className.endsWith(it) }
    }

    private fun isDecorativeImage(node: NodeCandidate): Boolean {
        return node.className.endsWith("ImageView") &&
            node.text.isNullOrBlank() &&
            node.contentDescription.isNullOrBlank() &&
            !node.clickable &&
            !node.longClickable
    }

    private fun estimateStatusBarBottom(nodes: List<NodeCandidate>): Int {
        val top = nodes
            .asSequence()
            .filter { it.packageName != "com.android.systemui" }
            .map { it.bounds.top }
            .filter { it > 0 }
            .minOrNull()
        return minOf(180, top ?: 96)
    }

    private fun NodeCandidate.absorbsChildText(): Boolean {
        return (clickable || scrollable || longClickable || checkable) &&
            children.any { it.visibleTextLeaves().isNotEmpty() }
    }

    private fun NodeCandidate.toSystemNode(id: Int): SystemNode {
        val childText = children
            .flatMap { it.visibleTextLeaves() }
            .distinct()
            .filter { it != label }
            .take(if (scrollable) MAX_SCROLLABLE_CHILD_TEXT else MAX_CHILD_TEXT)
        val nodeLabel = fieldContext
            .takeIf { isInputLike() && !it.isNullOrBlank() }
            ?: label.takeIf { it.isNotBlank() }
        return SystemNode(
            id = id,
            role = inferRole(),
            label = nodeLabel,
            text = text?.takeIf { it.isNotBlank() } ?: childText.takeIf { absorbsChildText() }?.joinToString(" | "),
            contentDescription = contentDescription?.takeIf { it.isNotBlank() },
            packageName = packageName,
            className = className,
            resourceId = resourceId?.takeIf { it.isNotBlank() },
            bounds = Rect(bounds),
            clickable = clickable,
            scrollable = scrollable,
            longClickable = longClickable,
            checkable = checkable,
            checked = checked,
            selected = selected,
            focused = focused,
            enabled = enabled,
        )
    }

    private fun NodeCandidate.inferRole(): String = when {
        scrollable -> "list"
        className.endsWith("EditText") -> "input"
        className.endsWith("Button") || clickable -> "button"
        checkable -> "toggle"
        className.endsWith("TextView") -> "text"
        className.endsWith("ImageView") -> "image"
        else -> className.substringAfterLast('.').ifBlank { "node" }.lowercase()
    }

    private fun NodeCandidate.withFieldContext(inherited: String? = null): NodeCandidate {
        val localContext = fieldLabelFromChildren() ?: fieldLabelFromResourceId() ?: inherited
        return copy(
            fieldContext = fieldContext ?: localContext.takeIf { isInputLike() && label.isBlank() },
            children = children.map { child ->
                child.withFieldContext(localContext)
            },
        )
    }

    private fun NodeCandidate.fieldLabelFromChildren(): String? {
        return children
            .asSequence()
            .mapNotNull { child -> child.label.takeIf { it.isLikelyFieldLabel() } }
            .firstOrNull()
    }

    private fun String.isLikelyFieldLabel(): Boolean {
        return this in setOf("To", "Cc", "Bcc", "From", "Subject")
    }

    private fun NodeCandidate.fieldLabelFromResourceId(): String? {
        val res = resourceId?.lowercase() ?: return null
        return when {
            "peoplekit" in res && "_to" in res -> "To"
            "peoplekit" in res && "_cc" in res -> "Cc"
            "peoplekit" in res && "_bcc" in res -> "Bcc"
            "subject" in res -> "Subject"
            "body" in res || res.endsWith(":id/editor") || res == "editor" -> "Compose email"
            else -> null
        }
    }

    private fun NodeCandidate.isInputLike(): Boolean {
        return className.endsWith("EditText")
    }

    private fun NodeCandidate.llmPriority(): Int {
        val childText = children
            .flatMap { it.visibleTextLeaves() }
            .take(4)
            .joinToString(" ")
        val searchable = listOfNotNull(label, text, contentDescription, resourceId, className, childText)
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
        if (bounds.top <= 240) score += 10
        score -= (bounds.top / 100).coerceAtMost(20)
        return score
    }

    private fun String.containsAny(vararg needles: String): Boolean {
        return needles.any { contains(it) }
    }

    private fun NodeCandidate.visibleTextLeaves(): List<String> {
        val own = listOfNotNull(text, contentDescription).filter { it.isNotBlank() }
        return own + children.flatMap { it.visibleTextLeaves() }
    }

    private data class NodeCandidate(
        val text: String?,
        val contentDescription: String?,
        val resourceId: String?,
        val className: String,
        val packageName: String?,
        val bounds: Rect,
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
        val fieldContext: String? = null,
        val children: List<NodeCandidate>,
    ) {
        val label: String get() = firstNonBlank(text, contentDescription)
        val hasUsefulText: Boolean get() = !text.isNullOrBlank() || !contentDescription.isNullOrBlank()
        val interactive: Boolean get() = clickable || scrollable || longClickable || checkable || focusable
    }

    private companion object {
        const val MAX_CHILD_TEXT = 8
        const val MAX_SCROLLABLE_CHILD_TEXT = 2
        const val MAX_LLM_NODES = 20

        val layoutClasses = setOf(
            "android.widget.FrameLayout",
            "android.widget.LinearLayout",
            "android.view.ViewGroup",
            "android.view.View",
        )
        val layoutClassSuffixes = setOf("Layout", "ViewGroup", "ComposeView")
    }
}

private fun String?.cleanText(): String? = this?.trim()?.replace(Regex("\\s+"), " ")

private fun firstNonBlank(vararg values: String?): String = values.firstOrNull { !it.isNullOrBlank() } ?: ""
