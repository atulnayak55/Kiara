package dev.kiara.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import dev.kiara.KiaraLog
import dev.kiara.parser.AccessibilityTreeParser

class KiaraAccessibilityService : AccessibilityService() {
    private val parser = AccessibilityTreeParser()
    private var lastGestureTime = 0L

    private var overlayView: android.view.View? = null
    private var overlayAnimator: android.animation.ObjectAnimator? = null
    private var windowManager: android.view.WindowManager? = null


    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: -1
        val packageName = event?.packageName?.toString().orEmpty()
        
        // Detect user touch intervention
        if (type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) {
            val now = System.currentTimeMillis()
            if (now - lastGestureTime > 500) {
                KiaraLog.d("accessibility.intervention", "User touched the screen. Stopping agent.")
                ScreenStateStore.onUserIntervention()
            }
        }

        ScreenStateStore.markDirty("eventType=$type package=$packageName")
    }

    override fun onInterrupt() = Unit

    override fun onServiceConnected() {
        super.onServiceConnected()
        KiaraLog.d("accessibility.connected", "service connected")
        ScreenStateStore.service = this
        ScreenStateStore.markDirty("service connected")
    }

    override fun onDestroy() {
        if (ScreenStateStore.service === this) {
            ScreenStateStore.service = null
        }
        hideOverlay()
        super.onDestroy()
    }

    fun updateOverlayState(running: Boolean) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (running) {
                showOverlay()
            } else {
                hideOverlay()
            }
        }
    }

    private fun showOverlay() {
        if (overlayView != null) return

        val wm = getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager
        windowManager = wm

        val view = android.view.View(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00FF8C00, 0xFFFF8C00.toInt())
            )
        }

        val density = resources.displayMetrics.density
        val params = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            (12 * density).toInt(),
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = android.view.Gravity.BOTTOM
        }

        wm.addView(view, params)
        overlayView = view

        overlayAnimator = android.animation.ObjectAnimator.ofFloat(view, "alpha", 0.1f, 1f).apply {
            duration = 1200
            repeatCount = android.animation.ValueAnimator.INFINITE
            repeatMode = android.animation.ValueAnimator.REVERSE
            start()
        }
    }

    private fun hideOverlay() {
        overlayAnimator?.cancel()
        overlayAnimator = null

        overlayView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (e: Exception) {
                KiaraLog.e("overlay", "Error removing overlay", e)
            }
        }
        overlayView = null
    }

    fun clickBounds(bounds: Rect): Boolean {
        KiaraLog.d("gesture.click", "center=(${bounds.centerX()},${bounds.centerY()}) bounds=$bounds")
        return tap(bounds.centerX().toFloat(), bounds.centerY().toFloat(), "click")
    }

    fun tapNormalized(x: Float, y: Float): String {
        val clampedX = x.coerceIn(0f, 1f)
        val clampedY = y.coerceIn(0f, 1f)
        val rootBounds = rootBounds()
        val absoluteX = rootBounds.left + rootBounds.width() * clampedX
        val absoluteY = rootBounds.top + rootBounds.height() * clampedY
        KiaraLog.d(
            "gesture.tap_normalized",
            "normalized=($clampedX,$clampedY) absolute=($absoluteX,$absoluteY) root=$rootBounds",
        )
        return if (tap(absoluteX, absoluteY, "tap_normalized")) {
            "Tapped normalized coordinate ($clampedX,$clampedY)."
        } else {
            "Failed to tap normalized coordinate ($clampedX,$clampedY)."
        }
    }

    private fun tap(x: Float, y: Float, label: String): Boolean {
        val path = Path().apply {
            moveTo(x, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        KiaraLog.d("gesture.$label", "point=($x,$y)")
        lastGestureTime = System.currentTimeMillis()
        return dispatchGesture(gesture, null, null)
    }

    fun captureCurrentScreen() = parseCurrentScreen()

    fun performBack(): String = performGlobal("back", GLOBAL_ACTION_BACK)

    fun performHome(): String = performGlobal("home", GLOBAL_ACTION_HOME)

    fun performRecentApps(): String = performGlobal("recent_apps", GLOBAL_ACTION_RECENTS)

    fun openNotifications(): String = performGlobal("swipe_down_notification", GLOBAL_ACTION_NOTIFICATIONS)

    fun setTextInFocusedField(text: String): String {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return "No focused text field."
        return try {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            KiaraLog.d("input.set_text", "textLength=${text.length}")
            if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                "Set focused text."
            } else {
                "Failed to set focused text."
            }
        } finally {
            focused.recycle()
        }
    }

    fun setTextInBounds(bounds: Rect, text: String): String {
        val root = rootInActiveWindow ?: return "No active window."
        return try {
            val target = findNodeByBounds(root, bounds)
                ?: return "No text node at bounds $bounds."
            try {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                KiaraLog.d("input.set_node_text", "bounds=$bounds textLength=${text.length}")
                if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    "Set node text."
                } else {
                    "Failed to set node text."
                }
            } finally {
                target.recycle()
            }
        } finally {
            root.recycle()
        }
    }

    fun clearTextInBounds(bounds: Rect): String {
        val root = rootInActiveWindow ?: return "No active window."
        return try {
            val target = findNodeByBounds(root, bounds)
                ?: return "No text node at bounds $bounds."
            try {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                KiaraLog.d("input.clear_node_text", "bounds=$bounds")
                if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    "Cleared node text."
                } else {
                    "Failed to clear node text."
                }
            } finally {
                target.recycle()
            }
        } finally {
            root.recycle()
        }
    }

    fun swipeVertical(up: Boolean): String {
        val rootBounds = rootBounds()
        val x = rootBounds.centerX().toFloat()
        val startY = rootBounds.top + rootBounds.height() * if (up) 0.78f else 0.22f
        val endY = rootBounds.top + rootBounds.height() * if (up) 0.22f else 0.78f
        return dispatchSwipe("swipe_${if (up) "up" else "down"}", x, startY, x, endY)
    }

    fun swipeHorizontal(left: Boolean): String {
        val rootBounds = rootBounds()
        val y = rootBounds.centerY().toFloat()
        val startX = rootBounds.left + rootBounds.width() * if (left) 0.82f else 0.18f
        val endX = rootBounds.left + rootBounds.width() * if (left) 0.18f else 0.82f
        return dispatchSwipe("swipe_${if (left) "left" else "right"}", startX, y, endX, y)
    }

    private fun performGlobal(label: String, action: Int): String {
        KiaraLog.d("global_action", label)
        return if (performGlobalAction(action)) {
            "Performed $label."
        } else {
            "Failed to perform $label."
        }
    }

    private fun dispatchSwipe(label: String, startX: Float, startY: Float, endX: Float, endY: Float): String {
        KiaraLog.d("gesture.$label", "from=($startX,$startY) to=($endX,$endY)")
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 350))
            .build()
        lastGestureTime = System.currentTimeMillis()
        return if (dispatchGesture(gesture, null, null)) {
            "Performed $label."
        } else {
            "Failed to perform $label."
        }
    }

    private fun findNodeByBounds(node: AccessibilityNodeInfo, targetBounds: Rect): AccessibilityNodeInfo? {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds == targetBounds && node.isEnabled) {
            return AccessibilityNodeInfo.obtain(node)
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            try {
                val match = findNodeByBounds(child, targetBounds)
                if (match != null) return match
            } finally {
                child.recycle()
            }
        }
        return null
    }

    private fun rootBounds(): Rect {
        val root = rootInActiveWindow
        val bounds = Rect()
        try {
            root?.getBoundsInScreen(bounds)
            if (bounds.isEmpty) {
                bounds.set(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
            }
            return bounds
        } finally {
            root?.recycle()
        }
    }

    private fun parseCurrentScreen(): dev.kiara.parser.ParsedScreen? {
        val root = rootInActiveWindow ?: return null
        return try {
            KiaraLog.d("accessibility.parse", "rootPackage=${root.packageName} childCount=${root.childCount}")
            val parsed = parser.parse(root)
            ScreenStateStore.update(parsed)
            parsed
        } finally {
            root.recycle()
        }
    }
}
