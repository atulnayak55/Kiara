package dev.kiara.reminder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

data class TimedTask(
    val id: String,
    val dueAtMillis: Long,
    val instruction: String,
    val createdAtMillis: Long,
)

object TimedTaskStore {
    private const val PREFS_NAME = "kiara_timed_tasks"
    private const val KEY_TASKS = "tasks"

    @Synchronized
    fun add(context: Context, timeString: String, instruction: String): AddResult {
        val dueAt = parseNextDueAt(timeString)
            ?: return AddResult(error = "Timed task time must be HH:mm.")
        val task = TimedTask(
            id = UUID.randomUUID().toString(),
            dueAtMillis = dueAt,
            instruction = instruction.trim(),
            createdAtMillis = System.currentTimeMillis(),
        )
        val tasks = load(context).toMutableList()
        tasks += task
        save(context, tasks)
        return AddResult(task = task)
    }

    @Synchronized
    fun dueTasks(context: Context, nowMillis: Long = System.currentTimeMillis()): List<TimedTask> {
        return load(context).filter { it.dueAtMillis <= nowMillis }
    }

    @Synchronized
    fun remove(context: Context, ids: Set<String>) {
        if (ids.isEmpty()) return
        save(context, load(context).filterNot { it.id in ids })
    }

    @Synchronized
    fun nextDueAt(context: Context): Long? {
        return load(context).minOfOrNull { it.dueAtMillis }
    }

    @Synchronized
    fun count(context: Context): Int = load(context).size

    private fun load(context: Context): List<TimedTask> {
        val raw = prefs(context).getString(KEY_TASKS, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val dueAtMillis = item.optLong("due_at_millis", 0L)
                val instruction = item.optString("instruction").takeIf { it.isNotBlank() } ?: continue
                val createdAtMillis = item.optLong("created_at_millis", 0L)
                if (dueAtMillis > 0L) {
                    add(TimedTask(id, dueAtMillis, instruction, createdAtMillis))
                }
            }
        }
    }

    private fun save(context: Context, tasks: List<TimedTask>) {
        val array = JSONArray()
        tasks.sortedBy { it.dueAtMillis }.forEach { task ->
            array.put(
                JSONObject()
                    .put("id", task.id)
                    .put("due_at_millis", task.dueAtMillis)
                    .put("instruction", task.instruction)
                    .put("created_at_millis", task.createdAtMillis),
            )
        }
        prefs(context).edit().putString(KEY_TASKS, array.toString()).apply()
    }

    private fun parseNextDueAt(timeString: String): Long? {
        val parts = timeString.trim().split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null

        val calendar = Calendar.getInstance()
        val now = calendar.timeInMillis
        calendar.set(Calendar.HOUR_OF_DAY, hour)
        calendar.set(Calendar.MINUTE, minute)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        if (calendar.timeInMillis <= now) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar.timeInMillis
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

data class AddResult(
    val task: TimedTask? = null,
    val error: String? = null,
)
