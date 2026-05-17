package dev.kiara.events

import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.kiara.KiaraLog
import dev.kiara.MainActivity

class KiaraNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence("android.title")?.toString().orEmpty()
        val text = extras.getCharSequence("android.text")?.toString().orEmpty()
        val bigText = extras.getCharSequence("android.bigText")?.toString().orEmpty()
        val body = listOf(text, bigText).filter { it.isNotBlank() }.joinToString(" ")

        val rule = EventRuleStore.consumeMatchingNotification(
            context = this,
            packageName = sbn.packageName,
            title = title,
            text = body,
        ) ?: return

        KiaraLog.d(
            "event.rule.matched",
            "rule=${rule.id} consumed=true package=${sbn.packageName} title=$title text=$body task=${rule.task}",
        )
        val instruction = "Event due now: ${rule.name} sent a message in ${sbn.packageName}. Task: ${rule.task}. This one-time rule has already been removed. Do not create another rule."
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_RUN_EVENT_TASK
            putExtra(MainActivity.EXTRA_EVENT_TASK, instruction)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { startActivity(intent) }
            .onFailure { KiaraLog.e("event.rule.launch", "Failed to launch Kiara", it) }
    }
}
