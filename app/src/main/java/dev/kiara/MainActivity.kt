package dev.kiara

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.kiara.accessibility.ScreenStateStore
import dev.kiara.agent.AgentAction
import dev.kiara.agent.AgentActionParser
import dev.kiara.agent.KiaraPrompt
import dev.kiara.apps.AppInventory
import dev.kiara.apps.AppLauncher
import dev.kiara.cloud.CloudAdvisor
import dev.kiara.events.EventRuleStore
import dev.kiara.model.KiaraModelRunner
import dev.kiara.parser.ParsedScreen
import dev.kiara.reminder.KiaraSchedulerService
import dev.kiara.reminder.TimedTaskStore
import dev.kiara.shizuku.ShizukuStatus
import dev.kiara.users.UserDirectory
import dev.kiara.users.UserProfile
import java.util.concurrent.Executors

class MainActivity : Activity() {
    companion object {
        const val ACTION_RUN_TIMED_TASK = "dev.kiara.action.RUN_TIMED_TASK"
        const val ACTION_RUN_EVENT_TASK = "dev.kiara.action.RUN_EVENT_TASK"
        const val EXTRA_TIMED_TASK = "timed_task"
        const val EXTRA_EVENT_TASK = "event_task"

        const val MAX_AGENT_STEPS = 12
        const val STEP_SETTLE_MS = 900L
        const val CLOUD_BACKEND_URL = "http://46.225.99.187:8001"
        const val PREFS_NAME = "kiara_settings"
        const val KEY_AGENT_MODE = "agent_mode"
    }

    private enum class AgentMode(val label: String) {
        LOCAL("Local"),
        CLOUD("Cloud"),
    }

    private lateinit var statusText: TextView
    private lateinit var chatLog: TextView
    private lateinit var treePreview: TextView
    private lateinit var input: EditText
    private lateinit var modeButton: Button
    private lateinit var modelRunner: KiaraModelRunner
    private lateinit var cloudAdvisor: CloudAdvisor
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var agentMode = AgentMode.CLOUD
    private var gmailRecipientProvided = false
    private var gmailBodyProvided = false
    private var gmailSendClicked = false
    private var whatsappDraftProvided = false
    @Volatile private var cancelled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelRunner = KiaraModelRunner(applicationContext)
        cloudAdvisor = CloudAdvisor(CLOUD_BACKEND_URL)
        agentMode = loadAgentMode()
        setContentView(buildUi())
        requestNotificationPermissionIfNeeded()
        KiaraSchedulerService.start(this)
        refresh()
        handleTimedTaskIntent(intent)
        handleEventTaskIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTimedTaskIntent(intent)
        handleEventTaskIntent(intent)
    }

    override fun onDestroy() {
        cancelled = true
        executor.execute { modelRunner.close() }
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun showNotification(message: String) {
        runOnUiThread {
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
        }
        try {
            val manager = getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val channelId = "kiara_notifications"
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val channel = android.app.NotificationChannel(channelId, "Kiara", android.app.NotificationManager.IMPORTANCE_HIGH)
                manager.createNotificationChannel(channel)
            }
            val builder = android.app.Notification.Builder(this, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Kiara")
                .setContentText(message)
                .setAutoCancel(true)
            manager.notify(System.currentTimeMillis().toInt(), builder.build())
        } catch (e: Exception) {
            KiaraLog.e("notification", "Failed to show notification", e)
        }
    }

    private fun scheduleTimedTask(instruction: String, timeString: String): String {
        val result = TimedTaskStore.add(this, timeString, instruction)
        val task = result.task ?: return result.error ?: "Timed task could not be scheduled."
        KiaraSchedulerService.start(this)

        val formattedTime = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(task.dueAtMillis))
        val confirmation = "Timed task set for $formattedTime: $instruction"
        showNotification(confirmation)
        KiaraLog.d(
            "scheduler.task.schedule",
            "id=${task.id} dueAt=${task.dueAtMillis} instruction=$instruction",
        )
        return confirmation
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
        }
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 24)
            setBackgroundColor(0xFFF7F8FA.toInt())
        }

        root.addView(TextView(this).apply {
            text = "Kiara"
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF101418.toInt())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })

        statusText = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFF4B5563.toInt())
            setPadding(0, 8, 0, 16)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(statusText)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 8)
        }
        row1.addView(Button(this).apply {
            text = "Refresh"
            setOnClickListener { refresh() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(Button(this).apply {
            text = "Service"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(Button(this).apply {
            text = "Shizuku"
            setOnClickListener {
                ShizukuStatus.requestPermissionIfNeeded()
                refresh()
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 16)
        }
        row2.addView(Button(this).apply {
            text = "Load Model"
            setOnClickListener { loadModel() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f))

        modeButton = Button(this).apply {
            setOnClickListener { toggleAgentMode() }
            typeface = Typeface.DEFAULT_BOLD
        }
        updateModeButton()
        row2.addView(modeButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row2)

        root.addView(Button(this).apply {
            text = "Add User"
            setOnClickListener { showAddUserDialog() }
        })

        root.addView(Button(this).apply {
            text = "Notification Access"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        })

        chatLog = TextView(this).apply {
            text = "Instructions will appear here."
            textSize = 15f
            setTextColor(0xFF111827.toInt())
            setPadding(0, 18, 0, 18)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(chatLog)

        input = EditText(this).apply {
            hint = "Type an instruction for Kiara..."
            minLines = 2
            maxLines = 4
            setSingleLine(false)
        }
        root.addView(input)

        root.addView(Button(this).apply {
            text = "Send instruction"
            setOnClickListener { submitInstruction() }
        })

        root.addView(TextView(this).apply {
            text = "Current LLM view"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF101418.toInt())
            setPadding(0, 18, 0, 8)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })

        treePreview = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFF1F2937.toInt())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(ScrollView(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(treePreview)
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f,
        ))

        return root
    }

    private fun refresh() {
        statusText.text = "Mode: ${agentMode.label}\n${ShizukuStatus.summary()}\n${modelRunner.status()}"
        val screen = ScreenStateStore.captureIfNeeded(force = true)
        treePreview.text = screen?.toLlmJson() ?: ScreenStateStore.llmJson()
        KiaraLog.d("refresh.status", statusText.text.toString())
    }

    private fun loadAgentMode(): AgentMode {
        val saved = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getString(KEY_AGENT_MODE, AgentMode.CLOUD.name)
        return AgentMode.values().firstOrNull { it.name == saved } ?: AgentMode.CLOUD
    }

    private fun toggleAgentMode() {
        agentMode = if (agentMode == AgentMode.CLOUD) AgentMode.LOCAL else AgentMode.CLOUD
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_AGENT_MODE, agentMode.name)
            .apply()
        updateModeButton()
        refresh()
        
        android.widget.Toast.makeText(this, "Switched to ${agentMode.label} mode", android.widget.Toast.LENGTH_SHORT).show()
        
        KiaraLog.d("agent.mode", agentMode.name)
    }

    private fun updateModeButton() {
        if (::modeButton.isInitialized) {
            val isCloud = agentMode == AgentMode.CLOUD
            modeButton.text = if (isCloud) "MODE: CLOUD (VM)" else "MODE: LOCAL (Device)"
            
            if (isCloud) {
                modeButton.setTextColor(0xFF3B82F6.toInt()) // Blue
            } else {
                modeButton.setTextColor(0xFF10B981.toInt()) // Green
            }
        }
    }

    private fun showAddUserDialog() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 8, 32, 0)
        }
        val nameInput = userField("Name")
        val contactInput = userField("Contact saved as")
        val instagramInput = userField("Instagram ID")
        val emailInput = userField("Email")
        form.addView(nameInput)
        form.addView(contactInput)
        form.addView(instagramInput)
        form.addView(emailInput)

        AlertDialog.Builder(this)
            .setTitle("Add user")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isBlank()) {
                    android.widget.Toast.makeText(this, "Name is required", android.widget.Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                UserDirectory.add(
                    this,
                    UserProfile(
                        name = name,
                        contactSaved = contactInput.text.toString().trim(),
                        instagram = instagramInput.text.toString().trim(),
                        email = emailInput.text.toString().trim(),
                    ),
                )
                android.widget.Toast.makeText(this, "Saved $name", android.widget.Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun userField(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setSingleLine(true)
        }
    }

    private fun handleTimedTaskIntent(intent: Intent?) {
        if (intent?.action != ACTION_RUN_TIMED_TASK) return
        val task = intent.getStringExtra(EXTRA_TIMED_TASK)?.trim().orEmpty()
        if (task.isBlank()) return

        KiaraLog.d("scheduler.task.accepted", task)
        val dueInstruction = "Timed task due now: $task. Execute it now. Do not schedule another timed task."
        submitInstruction(instructionOverride = dueInstruction, fromTimedTask = true)
        setIntent(Intent(this, MainActivity::class.java))
    }

    private fun handleEventTaskIntent(intent: Intent?) {
        if (intent?.action != ACTION_RUN_EVENT_TASK) return
        val task = intent.getStringExtra(EXTRA_EVENT_TASK)?.trim().orEmpty()
        if (task.isBlank()) return

        KiaraLog.d("event.task.accepted", task)
        submitInstruction(instructionOverride = task, fromTimedTask = true)
        setIntent(Intent(this, MainActivity::class.java))
    }

    private fun submitInstruction(
        instructionOverride: String? = null,
        fromTimedTask: Boolean = false,
    ) {
        val instruction = instructionOverride ?: input.text.toString().trim()
        if (instruction.isEmpty()) return
        val runMode = agentMode
        KiaraLog.d("instruction.received", instruction)
        ScreenStateStore.resetUserIntervention()
        if (!fromTimedTask) {
            input.setText("")
            input.clearFocus()
            currentFocus?.clearFocus()
            getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(input.windowToken, 0)
        }
        val screenJson = ScreenStateStore.captureIfNeeded(force = true)?.toLlmJson()
        if (screenJson == null) {
            KiaraLog.e("screen.missing", "Accessibility service has not captured a screen yet.")
            chatLog.text = "You: $instruction\n\nKiara: accessibility service has not captured a screen yet."
            refresh()
            return
        }
        KiaraLog.d("screen.llm_json", screenJson)

        chatLog.text = "You: $instruction\n\nKiara: thinking..."
        executor.execute {
            ScreenStateStore.setAgentRunning(true)
            try {
                val loadResult = if (runMode == AgentMode.CLOUD) {
                    "Cloud advisor: $CLOUD_BACKEND_URL"
                } else {
                    val result = modelRunner.load()
                    KiaraLog.d("model.load_result", result)
                    modelRunner.startTask(KiaraPrompt.systemInstruction())
                    result
                }
                val transcript = runAgentLoop(
                    instruction = instruction,
                    initialLoadResult = "${runMode.label}: $loadResult",
                    runMode = runMode,
                )

                runOnUiThread {
                    chatLog.text = transcript
                    refresh()
                }
            } finally {
                ScreenStateStore.setAgentRunning(false)
            }
        }
    }

    private fun runAgentLoop(
        instruction: String,
        initialLoadResult: String,
        runMode: AgentMode,
    ): String {
        val previousActions = mutableListOf<String>()
        var appInventory: String? = null
        var userProfile: String? = null
        gmailRecipientProvided = false
        gmailBodyProvided = false
        gmailSendClicked = false
        whatsappDraftProvided = false
        val transcript = StringBuilder()
        transcript.appendLine("You: $instruction")
        transcript.appendLine()
        transcript.appendLine("Model: $initialLoadResult")

        for (step in 1..MAX_AGENT_STEPS) {
            if (cancelled || ScreenStateStore.userIntervened) {
                transcript.appendLine()
                val reason = if (cancelled) "cancelled (activity destroyed)" else "user intervention detected"
                transcript.appendLine("Step $step: stopped ($reason).")
                KiaraLog.d("agent.stopped", "step=$step reason=$reason")
                break
            }

            if (step > 1 && (step - 1) % 2 == 0) {
                modelRunner.resetConversation()
                KiaraLog.d("agent.context_compact", "Recreated conversation before step $step")
            }

            val currentScreen = ScreenStateStore.captureIfNeeded(force = true)
            val currentScreenJson = currentScreen?.toLlmJson()
            if (currentScreenJson == null) {
                transcript.appendLine()
                transcript.appendLine("Step $step: no accessibility tree available.")
                break
            }

            val completion = detectCompletion(instruction, currentScreen)
            if (completion != null) {
                transcript.appendLine()
                transcript.appendLine("Step $step: goal complete ($completion).")
                KiaraLog.d("agent.done.detected", "step=$step $completion")
                break
            }

            KiaraLog.d("agent.step", "step=$step goal=$instruction")
            KiaraLog.d("screen.llm_json.step_$step", currentScreenJson)

            val prompt = KiaraPrompt.buildStep(
                screenJson = currentScreenJson,
                instruction = instruction,
                step = step,
                previousActions = previousActions,
                appInventory = appInventory,
                userProfile = userProfile,
            )
            KiaraLog.d("llm.prompt.step_$step", prompt)

            val rawResponse = if (runMode == AgentMode.CLOUD) {
                cloudAdvisor.advise(
                    goal = instruction,
                    screenJson = currentScreenJson,
                    packageName = currentScreen.packageName,
                    previousActions = previousActions.takeLast(2),
                    appInventory = appInventory,
                    userProfile = userProfile,
                )
            } else {
                modelRunner.generate(prompt)
            }
            KiaraLog.d("llm.raw_response.step_$step", rawResponse.ifBlank { "(empty)" })

            val action = AgentActionParser.parse(rawResponse)
            KiaraLog.d("action.parsed.step_$step", action?.toJson() ?: "(none)")

            transcript.appendLine()
            transcript.appendLine("Step $step")
            transcript.appendLine("Raw: ${rawResponse.ifBlank { "(empty)" }}")
            transcript.appendLine("Parsed: ${action?.toJson() ?: "(none)"}")
            action?.userMessage?.takeIf { it.isNotBlank() }?.let {
                transcript.appendLine("Kiara: $it")
            }
            action?.reason?.takeIf { it.isNotBlank() }?.let {
                KiaraLog.d("action.reason.step_$step", it)
            }
            action?.verify?.takeIf { it.isNotBlank() }?.let {
                KiaraLog.d("action.verify.step_$step", it)
            }

            if (action == null) {
                transcript.appendLine("Execution: could not parse action.")
                break
            }

            if (action.action == "call_again" && action.time != null) {
                val taskInstruction = action.text
                    ?: action.userMessage
                    ?: instruction
                val result = scheduleTimedTask(taskInstruction, action.time)
                transcript.appendLine("Execution: $result")
                break
            }

            if (action.action == "create_rule") {
                val result = createEventRule(action)
                transcript.appendLine("Execution: $result")
                break
            }

            if (action.action == "push_notification") {
                val message = action.userMessage ?: action.text ?: "Task complete."
                val blockedCompletion = blockedCompletionReason(instruction, currentScreen)
                if (blockedCompletion != null) {
                    val result = "Rejected premature completion: $blockedCompletion"
                    transcript.appendLine("Execution: $result")
                    KiaraLog.d("agent.done.rejected", "step=$step action=push_notification reason=$blockedCompletion")
                    previousActions += "Step $step: model tried to finish, but $blockedCompletion"
                    continue
                }
                showNotification(message)
                transcript.appendLine("Execution: goal complete. Notification: $message")
                KiaraLog.d("agent.done", "step=$step action=push_notification message=$message")
                break
            }

            if (action.action == null) {
                val blockedCompletion = blockedCompletionReason(instruction, currentScreen)
                if (blockedCompletion != null) {
                    val result = "Rejected premature completion: $blockedCompletion"
                    transcript.appendLine("Execution: $result")
                    KiaraLog.d("agent.done.rejected", "step=$step action=null reason=$blockedCompletion")
                    previousActions += "Step $step: model tried to finish, but $blockedCompletion"
                    continue
                }
                transcript.appendLine("Execution: goal complete.")
                KiaraLog.d("agent.done", "step=$step action=null")
                if (!action.userMessage.isNullOrBlank()) {
                    showNotification(action.userMessage)
                }
                break
            }

            val execution = if (action.action == "fetch_apps") {
                appInventory = AppInventory.toPrompt(applicationContext)
                "Fetched apps."
            } else if (action.action == "fetch_user") {
                val name = action.name ?: action.text
                if (name.isNullOrBlank()) {
                    "fetch_user action missing name."
                } else {
                    userProfile = UserDirectory.promptFor(applicationContext, name)
                    "Fetched user profile: $userProfile"
                }
            } else {
                executeAction(action)
            }
            KiaraLog.d("action.execution.step_$step", execution)
            transcript.appendLine("Execution: $execution")
            previousActions += "Completed step $step: action=${action.toJson()} result=$execution"

            if (action.action !in setOf("fetch_apps", "fetch_user")) {
                Thread.sleep(STEP_SETTLE_MS)
                val updatedScreen = ScreenStateStore.captureIfNeeded(force = true)
                val updatedCompletion = updatedScreen?.let { detectCompletion(instruction, it) }
                if (updatedCompletion != null) {
                    transcript.appendLine("Execution: goal complete ($updatedCompletion).")
                    KiaraLog.d("agent.done.detected", "step=$step $updatedCompletion")
                    break
                }
            }
        }

        if (previousActions.size >= MAX_AGENT_STEPS) {
            transcript.appendLine()
            transcript.appendLine("Stopped after $MAX_AGENT_STEPS steps.")
            KiaraLog.d("agent.max_steps", "Stopped after $MAX_AGENT_STEPS steps")
        }

        return transcript.toString()
    }

    private fun executeAction(action: AgentAction): String {
        return when {
            isSelfTextEdit(action) -> "Blocked text edit in Kiara's own instruction box; open the target app first."
            action.action == "clear_text" && action.id != null -> executeClearText(action.id)
            action.action == "clear_text" -> "clear_text action missing id."
            action.action == "set_text" && action.text != null && action.id != null -> executeTargetedSetText(action.id, action.text)
            action.action == "set_text" && action.text != null -> executeFocusedSetText(action.text)
            action.action == "set_text" -> "set_text action missing text."
            action.action == "click" && action.id != null && shouldBlockClick(action.id) -> blockedClickMessage(action.id)
            action.action == "click" && action.id != null -> executeClickNode(action.id)
            action.action == "click" -> "Click action missing id."
            action.action == "tap" && action.x != null && action.y != null ->
                ScreenStateStore.tapNormalized(action.x, action.y)
            action.action == "tap" -> "Tap action missing x/y."
            action.action == "open_app" && !action.appName.isNullOrBlank() ->
                AppLauncher.open(applicationContext, action.appName)
            action.action == "open_app" && !action.packageName.isNullOrBlank() ->
                AppLauncher.open(applicationContext, action.packageName)
            action.action == "open_app" -> "open_app action missing app."
            action.action?.startsWith("open_") == true ->
                AppLauncher.openShortcut(applicationContext, action.action)
            action.id == null && action.action != null -> ScreenStateStore.executeSystemAction(action.action)
            else -> "Unsupported action: ${action.action}"
        }
    }

    private fun createEventRule(action: AgentAction): String {
        val event = action.event ?: "message"
        if (event != "message") return "Only message event rules are supported right now."
        val name = action.name ?: action.text
        val task = action.task ?: action.userMessage
        if (name.isNullOrBlank()) return "create_rule action missing name."
        if (task.isNullOrBlank()) return "create_rule action missing task."

        val result = EventRuleStore.createMessageRule(this, name, task)
        val rule = result.rule ?: return result.error ?: "Could not create event rule."
        val message = EventRuleStore.describe(rule)
        showNotification(message)
        KiaraLog.d("event.rule.created", message)
        return message
    }

    private fun isSelfTextEdit(action: AgentAction): Boolean {
        val packageName = ScreenStateStore.latestScreen?.packageName
        return packageName == "dev.kiara" &&
            action.action in setOf("set_text", "clear_text")
    }

    private fun executeClearText(id: Int): String {
        val screen = ScreenStateStore.latestScreen ?: return "No parsed screen available."
        val node = screen.byId[id] ?: return "No node with id=$id."
        if (screen.packageName == "com.google.android.gm") {
            if (node.looksLikeBodyTarget()) gmailBodyProvided = false
            if (node.looksLikeRecipientField()) gmailRecipientProvided = false
        }
        if (screen.packageName == "com.whatsapp" && node.looksLikeWhatsAppEntry()) {
            whatsappDraftProvided = false
        }

        val directResult = ScreenStateStore.clearNodeText(id)
        if (directResult == "Cleared node text.") return directResult

        val clickResult = ScreenStateStore.clickNode(id)
        Thread.sleep(250)
        val focusedResult = ScreenStateStore.setFocusedText("")
        return "$directResult Fallback: $clickResult $focusedResult"
    }

    private fun executeTargetedSetText(id: Int, text: String): String {
        val screen = ScreenStateStore.latestScreen ?: return "No parsed screen available."
        val node = screen.byId[id] ?: return "No node with id=$id."
        val gmail = screen.packageName == "com.google.android.gm"

        if (gmail && node.looksLikeRecipientTarget(text)) {
            gmailRecipientProvided = true
        }
        if (gmail && node.looksLikeBodyTarget()) {
            gmailBodyProvided = true
        }
        if (node.role != "input") {
            val clickResult = ScreenStateStore.clickNode(id)
            return if (node.looksLikeRecipientTarget(text)) {
                "$clickResult Selected matching recipient."
            } else {
                "$clickResult Target was not an input; skipped text injection."
            }
        }

        val directResult = ScreenStateStore.setNodeText(id, text)
        if (directResult == "Set node text.") {
            rememberWhatsAppDraftIfNeeded(screen, node, text)
            return directResult
        }

        val clickResult = ScreenStateStore.clickNode(id)
        Thread.sleep(250)
        val focusedResult = ScreenStateStore.setFocusedText(text)
        if (focusedResult == "Set focused text.") {
            rememberWhatsAppDraftIfNeeded(screen, node, text)
        }
        return "$directResult Fallback: $clickResult $focusedResult"
    }

    private fun executeFocusedSetText(text: String): String {
        val screen = ScreenStateStore.latestScreen
        val focusedEntry = screen?.nodes?.firstOrNull { node ->
            node.focused && node.looksLikeWhatsAppEntry()
        }
        val result = ScreenStateStore.setFocusedText(text)
        if (result == "Set focused text." && screen != null && focusedEntry != null) {
            rememberWhatsAppDraftIfNeeded(screen, focusedEntry, text)
        }
        return result
    }

    private fun rememberWhatsAppDraftIfNeeded(
        screen: ParsedScreen,
        node: dev.kiara.parser.SystemNode,
        text: String,
    ) {
        if (screen.packageName == "com.whatsapp" && node.looksLikeWhatsAppEntry() && text.isNotBlank()) {
            whatsappDraftProvided = true
        }
    }

    private fun shouldBlockClick(id: Int): Boolean {
        val screen = ScreenStateStore.latestScreen ?: return false
        val node = screen.byId[id] ?: return false
        if (screen.packageName != "com.google.android.gm") return false
        if (node.resourceId?.endsWith(":id/send") != true) return false
        return !gmailComposeLooksReady()
    }

    private fun blockedClickMessage(id: Int): String {
        return "Blocked click node $id: fill the Gmail To recipient and Compose email body before Send."
    }

    private fun gmailComposeLooksReady(): Boolean {
        val screen = ScreenStateStore.latestScreen ?: return false
        val recipientFilled = screen.nodes.any { node ->
            val value = listOfNotNull(node.text, node.label).joinToString(" ")
            node.resourceId?.contains("peoplekit") == true && "@" in value
        } || gmailRecipientProvided
        val bodyFilled = screen.nodes.any { node ->
            node.looksLikeBodyTarget() &&
                node.text?.isNotBlank() == true &&
                node.text != "Compose email"
        } || gmailBodyProvided
        return recipientFilled && bodyFilled
    }

    private fun executeClickNode(id: Int): String {
        val screen = ScreenStateStore.latestScreen
        val node = screen?.byId?.get(id)
        if (
            screen?.packageName == "com.whatsapp" &&
            whatsappDraftProvided &&
            node != null &&
            !node.looksLikeWhatsAppSendButton() &&
            node.isUnsafeWhatsAppDraftClick()
        ) {
            val redirected = clickWhatsAppSendButton(screen)
            return "Redirected unsafe WhatsApp click on node $id to Send. $redirected"
        }
        val clickedGmailSend = screen?.packageName == "com.google.android.gm" &&
            node?.looksLikeGmailSendButton() == true &&
            gmailComposeLooksReady()
        val result = ScreenStateStore.clickNode(id)
        if (clickedGmailSend && result.startsWith("Clicked")) {
            gmailSendClicked = true
        }
        return result
    }

    private fun clickWhatsAppSendButton(screen: ParsedScreen): String {
        val sendNode = screen.nodes.firstOrNull { it.looksLikeWhatsAppSendButton() }
            ?: screen.nodes.firstOrNull { it.resourceId?.endsWith(":id/voice_note_btn") == true }
            ?: screen.nodes
                .filter { it.role == "button" && it.bounds.left >= 900 }
                .maxByOrNull { it.bounds.bottom }

        return if (sendNode != null) {
            ScreenStateStore.clickNode(sendNode.id)
        } else {
            ScreenStateStore.tapNormalized(0.93f, 0.57f)
        }
    }

    private fun blockedCompletionReason(instruction: String, screen: ParsedScreen): String? {
        val goal = instruction.lowercase()
        return when {
            goal.isEmailGoal() && !emailGoalLooksComplete(screen) ->
                "email is not sent yet; fill To/body and press Gmail Send first"
            goal.isNavigationGoal() && detectCompletion(instruction, screen) == null ->
                "navigation has not visibly started yet"
            else -> null
        }
    }

    private fun emailGoalLooksComplete(screen: ParsedScreen): Boolean {
        if (!gmailSendClicked) return false
        if (screen.packageName != "com.google.android.gm") return true
        return !screen.looksLikeGmailComposeDraft()
    }

    private fun detectCompletion(instruction: String, screen: ParsedScreen): String? {
        val goal = instruction.lowercase()
        val packageName = screen.packageName.orEmpty().lowercase()
        val text = screen.nodes.joinToString(" ") { node ->
            listOfNotNull(
                node.role,
                node.label,
                node.text,
                node.contentDescription,
                node.resourceId,
            ).joinToString(" ")
        }.lowercase()

        if (goal.isNavigationGoal() && packageName.isNavigationPackage() && screen.looksLikeActiveNavigation()) {
            return "navigation started"
        }

        if (goal.isEmailGoal() && emailGoalLooksComplete(screen)) {
            return "email sent"
        }

        return null
    }

    private fun String.isEmailGoal(): Boolean {
        return containsAny(
            "email",
            "e-mail",
            "mail",
            "gmail",
        )
    }

    private fun String.isNavigationGoal(): Boolean {
        return containsAny(
            "navigate",
            "navigation",
            "directions",
            "route",
            "take me",
            "go to",
            "drive to",
            "walk to",
        )
    }

    private fun String.isNavigationPackage(): Boolean {
        return contains("maps") ||
            contains("waze") ||
            contains("com.google.android.apps.maps")
    }

    private fun ParsedScreen.looksLikeActiveNavigation(): Boolean {
        val nodeTexts = nodes.map { node ->
            listOfNotNull(
                node.label,
                node.text,
                node.contentDescription,
                node.resourceId,
            ).joinToString(" ").lowercase()
        }
        val allText = nodeTexts.joinToString(" ")
        if (allText.containsAny("start", "directions", "choose route", "route options")) return false
        return nodeTexts.any { value ->
            value.containsAny(
                "exit navigation",
                "end navigation",
                "stop navigation",
                "close navigation",
            )
        }
    }

    private fun ParsedScreen.looksLikeGmailComposeDraft(): Boolean {
        if (packageName != "com.google.android.gm") return false
        return nodes.any { node -> node.looksLikeBodyTarget() } ||
            nodes.any { node -> node.looksLikeRecipientField() } ||
            nodes.any { node -> node.looksLikeGmailSendButton() }
    }

    private fun String.containsAny(vararg needles: String): Boolean {
        return needles.any(::contains)
    }

    private fun dev.kiara.parser.SystemNode.looksLikeRecipientTarget(text: String): Boolean {
        val value = listOfNotNull(label, this.text, contentDescription, resourceId).joinToString(" ")
        return "@" in text && (
            label == "To" ||
                resourceId?.contains("peoplekit") == true ||
                value.contains("@")
            )
    }

    private fun dev.kiara.parser.SystemNode.looksLikeRecipientField(): Boolean {
        val value = listOfNotNull(label, text, contentDescription, resourceId).joinToString(" ")
        return label == "To" ||
            resourceId?.contains("peoplekit") == true ||
            value.contains("@")
    }

    private fun dev.kiara.parser.SystemNode.looksLikeBodyTarget(): Boolean {
        val res = resourceId.orEmpty()
        return label == "Compose email" ||
            res == "editor" ||
            res.endsWith(":id/editor") ||
            res.endsWith(":id/body") ||
            res.contains("compose_body")
    }

    private fun dev.kiara.parser.SystemNode.looksLikeGmailSendButton(): Boolean {
        val value = listOfNotNull(label, text, contentDescription, resourceId).joinToString(" ").lowercase()
        return resourceId?.endsWith(":id/send") == true ||
            value.contains("send")
    }

    private fun dev.kiara.parser.SystemNode.looksLikeWhatsAppEntry(): Boolean {
        return resourceId?.endsWith(":id/entry") == true ||
            (role == "input" && label == "Message")
    }

    private fun dev.kiara.parser.SystemNode.looksLikeWhatsAppSendButton(): Boolean {
        val value = listOfNotNull(label, text, contentDescription, resourceId).joinToString(" ").lowercase()
        return resourceId?.endsWith(":id/send") == true ||
            value.contains("send") ||
            (whatsappDraftProvided && resourceId?.endsWith(":id/voice_note_btn") == true)
    }

    private fun dev.kiara.parser.SystemNode.isUnsafeWhatsAppDraftClick(): Boolean {
        val res = resourceId.orEmpty()
        val value = listOfNotNull(label, text, contentDescription, resourceId).joinToString(" ").lowercase()
        return res.endsWith(":id/contact_photo_view") ||
            res.endsWith(":id/conversation_contact") ||
            res.endsWith(":id/whatsapp_toolbar_home") ||
            res.endsWith(":id/menuitem_overflow") ||
            value.contains("voice call") ||
            value.contains("video call") ||
            value.contains("more options")
    }

    private fun loadModel() {
        chatLog.text = "Kiara: loading model..."
        KiaraLog.d("model.load_button", "pressed")
        executor.execute {
            val result = modelRunner.load()
            KiaraLog.d("model.load_result", result)
            runOnUiThread {
                chatLog.text = "Kiara: $result"
                refresh()
            }
        }
    }
}
