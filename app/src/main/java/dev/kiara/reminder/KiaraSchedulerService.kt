package dev.kiara.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import dev.kiara.KiaraLog
import dev.kiara.MainActivity

class KiaraSchedulerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val checkRunnable = object : Runnable {
        override fun run() {
            checkDueTasks()
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification())
        handler.post(checkRunnable)
        KiaraLog.d("scheduler.service", "started")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_ADD_TASK) {
            val time = intent.getStringExtra(EXTRA_TIME).orEmpty()
            val instruction = intent.getStringExtra(EXTRA_INSTRUCTION).orEmpty()
            val result = TimedTaskStore.add(this, time, instruction)
            if (result.task != null) {
                KiaraLog.d(
                    "scheduler.task.add",
                    "id=${result.task.id} dueAt=${result.task.dueAtMillis} instruction=${result.task.instruction}",
                )
            } else {
                KiaraLog.e("scheduler.task.add", result.error ?: "failed")
            }
            updateNotification()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        KiaraLog.d("scheduler.service", "stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun checkDueTasks() {
        val due = TimedTaskStore.dueTasks(this)
        if (due.isEmpty()) {
            updateNotification()
            return
        }

        TimedTaskStore.remove(this, due.map { it.id }.toSet())
        updateNotification()
        due.forEach { task -> triggerTask(task) }
    }

    private fun triggerTask(task: TimedTask) {
        KiaraLog.d("scheduler.task.due", "id=${task.id} instruction=${task.instruction}")
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_RUN_TIMED_TASK
            putExtra(MainActivity.EXTRA_TIMED_TASK, task.instruction)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { startActivity(intent) }
            .onFailure { KiaraLog.e("scheduler.task.launch", "Failed to launch Kiara", it) }
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Kiara scheduler",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }

        val taskCount = TimedTaskStore.count(this)
        val nextDueAt = TimedTaskStore.nextDueAt(this)
        val text = if (taskCount == 0 || nextDueAt == null) {
            "Watching for timed Kiara tasks"
        } else {
            "Watching $taskCount timed task(s)"
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Kiara scheduler running")
            .setContentText(text)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_ADD_TASK = "dev.kiara.scheduler.ADD_TASK"
        const val EXTRA_TIME = "time"
        const val EXTRA_INSTRUCTION = "instruction"
        private const val CHANNEL_ID = "kiara_scheduler"
        private const val NOTIFICATION_ID = 2407
        private const val CHECK_INTERVAL_MS = 15_000L

        fun start(context: Context) {
            val intent = Intent(context, KiaraSchedulerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun addTask(context: Context, time: String, instruction: String) {
            val intent = Intent(context, KiaraSchedulerService::class.java).apply {
                action = ACTION_ADD_TASK
                putExtra(EXTRA_TIME, time)
                putExtra(EXTRA_INSTRUCTION, instruction)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
