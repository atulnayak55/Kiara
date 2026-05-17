package dev.kiara.accessibility

import dev.kiara.KiaraLog
import dev.kiara.parser.ParsedScreen

object ScreenStateStore {
    @Volatile
    var service: KiaraAccessibilityService? = null

    @Volatile
    var latestScreen: ParsedScreen? = null
        private set

    @Volatile
    var dirty: Boolean = true
        private set

    @Volatile
    var userIntervened: Boolean = false
        private set

    @Volatile
    var agentRunning: Boolean = false
        private set

    @Synchronized
    fun setAgentRunning(running: Boolean) {
        agentRunning = running
        service?.updateOverlayState(running)
    }

    @Synchronized
    fun markDirty(reason: String) {
        dirty = true
        KiaraLog.d("screen.dirty", reason)
    }

    @Synchronized
    fun onUserIntervention() {
        userIntervened = true
    }

    @Synchronized
    fun resetUserIntervention() {
        userIntervened = false
    }

    @Synchronized
    fun update(screen: ParsedScreen) {
        latestScreen = screen
        dirty = false
        KiaraLog.d("screen.update", "package=${screen.packageName} nodes=${screen.nodes.size}")
    }

    @Synchronized
    fun captureIfNeeded(force: Boolean = false): ParsedScreen? {
        val cached = latestScreen
        if (!force && !dirty && cached != null) {
            KiaraLog.d("screen.capture", "using cached screen package=${cached.packageName} nodes=${cached.nodes.size}")
            return cached
        }
        val activeService = service
        if (activeService == null) {
            KiaraLog.e("screen.capture", "Accessibility service is not connected.")
            return cached
        }
        KiaraLog.d("screen.capture", "capturing force=$force dirty=$dirty")
        return activeService.captureCurrentScreen() ?: cached
    }

    fun llmJson(): String = latestScreen?.toLlmJson() ?: "Accessibility service has not captured a screen yet."

    fun clickNode(id: Int): String {
        KiaraLog.d("click.request", "id=$id")
        val screen = latestScreen ?: return "No parsed screen available."
        val node = screen.byId[id] ?: return "No node with id=$id."
        val activeService = service ?: return "Accessibility service is not connected."
        KiaraLog.d(
            "click.node",
            "id=$id role=${node.role} label=${node.label} text=${node.text} bounds=${node.bounds}",
        )
        return if (activeService.clickBounds(node.bounds)) {
            "Clicked node $id."
        } else {
            "Failed to click node $id."
        }
    }

    fun tapNormalized(x: Float, y: Float): String {
        KiaraLog.d("tap.request", "x=$x y=$y")
        val activeService = service ?: return "Accessibility service is not connected."
        return activeService.tapNormalized(x, y)
    }

    fun setFocusedText(text: String): String {
        KiaraLog.d("input.request", "textLength=${text.length}")
        val activeService = service ?: return "Accessibility service is not connected."
        return activeService.setTextInFocusedField(text)
    }

    fun setNodeText(id: Int, text: String): String {
        KiaraLog.d("input.node_request", "id=$id textLength=${text.length}")
        val screen = latestScreen ?: return "No parsed screen available."
        val node = screen.byId[id] ?: return "No node with id=$id."
        val activeService = service ?: return "Accessibility service is not connected."
        return activeService.setTextInBounds(node.bounds, text)
    }

    fun clearNodeText(id: Int): String {
        KiaraLog.d("input.clear_request", "id=$id")
        val screen = latestScreen ?: return "No parsed screen available."
        val node = screen.byId[id] ?: return "No node with id=$id."
        val activeService = service ?: return "Accessibility service is not connected."
        return activeService.clearTextInBounds(node.bounds)
    }

    fun executeSystemAction(action: String): String {
        val activeService = service ?: return "Accessibility service is not connected."
        return when (action) {
            "back" -> activeService.performBack()
            "home" -> activeService.performHome()
            "recent_apps" -> activeService.performRecentApps()
            "swipe_up" -> activeService.swipeVertical(up = true)
            "swipe_down" -> activeService.swipeVertical(up = false)
            "swipe_left" -> activeService.swipeHorizontal(left = true)
            "swipe_right" -> activeService.swipeHorizontal(left = false)
            "swipe_down_notification" -> activeService.openNotifications()
            else -> "Unsupported system action: $action"
        }
    }
}
