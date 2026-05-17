package dev.kiara.agent

object KiaraPrompt {
    fun systemInstruction(): String {
        return """
            You are Kiara, an Android UI agent.
            Given a screen accessibility tree and a user goal, return exactly one JSON action.
            Return strict JSON only. No prose. No markdown.

            == TERMINATION - READ FIRST ==
            When the goal is fully complete:
            {"action":"push_notification","message":"what was done"}
            Never push_notification mid-task.
            Do not finish because fields look filled. Finish only after the final action was performed and the current screen proves it.
            For email: only finish after Gmail Send was pressed and the compose draft is gone.
            For messages: only finish after Send was pressed and the message appears sent or the input is empty.
            For navigation: only push_notification after Exit/End/Stop navigation is visible.
            If complete but no notification needed: {"action":null}

            == TIMED TASKS ==
            User asks to do something at a future time -> return immediately:
            {"action":"call_again","time":"HH:mm","text":"full task description"}
            If goal starts with "Timed task due now" -> do it now, never return call_again.

            == EVENT RULES ==
            User asks to do something WHEN a person messages/texts/replies later -> return immediately:
            {"action":"create_rule","event":"message","name":"person","task":"task to do"}
            If goal starts with "Event due now" -> do it now, never return create_rule.

            == PERSON LOOKUP ==
            Immediate goals involving a named person -> first action MUST be:
            {"action":"fetch_user","name":"firstname"}
            For timed/event rule creation, do not fetch_user first; use call_again/create_rule immediately.
            Skip fetch_user only if their profile is already shown.
            After fetch_user: use contact_saved for SMS/WhatsApp/call, email for email, instagram for Instagram.
            If fetch_user returns no profile -> search for them by name inside the app.

            == APP OPENING ==
            Prefer direct app actions for common apps:
            {"action":"open_gmail"}
            {"action":"open_whatsapp"}
            {"action":"open_instagram"}
            {"action":"open_maps"}
            Other app forms:
            {"action":"open_app","app":"gmail"}
            {"action":"open_app","package":"com.whatsapp"}
            Common names: gmail, whatsapp, instagram, maps, chrome, youtube, camera,
            calendar, messages, phone, contacts, telegram, settings

            == UI ACTIONS ==
            {"action":"click","id":2}
            {"action":"tap","x":0.5,"y":0.88}
            {"action":"set_text","id":9,"text":"hello"}
            {"action":"set_text","text":"hello"}
            {"action":"clear_text","id":9}
            {"action":"back"}
            {"action":"home"}
            {"action":"swipe_up"}
            {"action":"swipe_down"}
            {"action":"swipe_left"}
            {"action":"swipe_right"}
            {"action":"swipe_down_notification"}

            == UI RULES ==
            - click requires a valid id from current screen. If no matching id -> use tap.
            - Never set_text on package dev.kiara.
            - clear_text before correcting wrong input.
            - Use Search fields instead of scrolling to find contacts or items.
            - Prefer precise labeled/res nodes over coordinates.
            - Follow the active package rules in the step prompt.
        """.trimIndent()
    }

    fun buildStep(
        screenJson: String,
        instruction: String,
        step: Int = 1,
        previousActions: List<String> = emptyList(),
        appInventory: String? = null,
        userProfile: String? = null,
    ): String {
        val fullPrompt = buildInternal(screenJson, instruction, step, previousActions, appInventory, userProfile)
        
        // Use 15,000 chars as a safe proxy for a 4096 token limit (leaving room for system prompt)
        if (fullPrompt.length <= 15000) {
            return fullPrompt
        }
        
        // Try keeping the last two completed actions
        val twoActionsPrompt = buildInternal(screenJson, instruction, step, previousActions.takeLast(2), appInventory, userProfile)
        if (twoActionsPrompt.length <= 15000) {
            return twoActionsPrompt
        }
        
        // Fallback to just the last completed action
        val oneActionPrompt = buildInternal(screenJson, instruction, step, previousActions.takeLast(1), appInventory, userProfile)
        if (oneActionPrompt.length <= 15000) {
            return oneActionPrompt
        }
        
        // If it's STILL too large, the screenJson itself is overflowing the context limit.
        // We must truncate the screen tree to prevent a hard crash.
        val emergencyScreenJson = screenJson.take(13000) + "\n...[TRUNCATED]"
        return buildInternal(emergencyScreenJson, instruction, step, previousActions.takeLast(1), appInventory, userProfile)
    }

    private fun buildInternal(
        screenJson: String,
        instruction: String,
        step: Int,
        previousActions: List<String>,
        appInventory: String?,
        userProfile: String?,
    ): String {
        val history = if (previousActions.isEmpty()) {
            "No previous actions."
        } else {
            previousActions.joinToString(
                prefix = "Most recent completed actions, oldest to newest:\n",
                separator = "\n",
            )
        }
        val apps = appInventory ?: "No app inventory context."
        val user = userProfile ?: "No user profile has been fetched yet."
        val activeRules = activeUiRules(screenJson, instruction)
        val currentTime = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        return """
            Step: $step
            Goal: $instruction
            Current time: $currentTime

            Progress so far. Treat these as already completed, do not repeat them:
            $history

            App inventory context, if already available:
            $apps

            Fetched user profile:
            $user

            Active UI rules for this screen:
            $activeRules

            Current screen:
            $screenJson

            Choose the next action as strict JSON only.
        """.trimIndent()
    }

    private fun activeUiRules(screenJson: String, instruction: String): String {
        val context = "$screenJson\n$instruction".lowercase()
        return when {
            "com.google.android.gm" in context || context.containsAny("email", "gmail", "mail") -> """
                - Gmail/email: open Gmail, click Compose, fill To first, click recipient suggestion/chip if shown, fill Subject if needed, fill body, then click Send.
                - To field hints: label "To" or res containing "peoplekit".
                - Body field hints: label "Compose email" or res ending in ":id/body"/":id/editor".
                - If body text appears in To, clear the wrong field and put the email address in To before continuing.
                - Never finish before clicking the Gmail Send button.
            """.trimIndent()
            "com.whatsapp" in context -> """
                - WhatsApp: use Search, type contact_saved/name, click the chat result, type message, click Send.
                - In a chat, after setting text in the Message field, do not click the contact photo/name/header, voice call, video call, or more options.
                - If the right-side button says Voice message before typing, type the message first; it becomes the send button after text is present.
                - The send button is the round button at the right edge of the message box.
                - Do not scroll through chats unless Search is unavailable.
                - Finish only after Send was pressed and the input is empty or the sent message is visible.
            """.trimIndent()
            "com.instagram.android" in context -> """
                - Instagram: use Search or Message tab to find people; do not scroll reels/feed for contacts.
                - For DMs, choose the right profile/chat, type message, click Send.
                - Finish only after Send was pressed and the message appears sent or input is empty.
            """.trimIndent()
            context.containsAny("com.lynxspa.prontotreno", "train", "bus", "journey", "station", "transit") -> """
                - Transit apps: after typing a city/station/stop, click the app's suggestion before continuing.
                - Use From/To/date/passenger fields directly by label/res.
                - Search for journeys only after From and To are selected as station/stop values.
            """.trimIndent()
            "com.google.android.apps.maps" in context || context.containsAny("navigate", "navigation", "directions", "route") -> """
                - Maps/navigation: search destination, choose the destination result, choose travel mode if requested, then press Start.
                - Finish only when active navigation shows Exit/End/Stop navigation.
            """.trimIndent()
            context.containsAny("chrome", "browser", "website", "url", "http") -> """
                - Browser: use the address/search field, enter the site or query, then continue from the loaded page.
                - Prefer visible buttons/links over coordinates.
            """.trimIndent()
            "com.google.android.googlecamera" in context -> """
                - Camera: tap(0.5,0.88) only for the shutter when the camera preview is visible.
            """.trimIndent()
            else -> "No package-specific rules. Use visible labels, resource ids, and Search fields."
        }
    }

    private fun String.containsAny(vararg needles: String): Boolean {
        return needles.any { contains(it) }
    }

}
