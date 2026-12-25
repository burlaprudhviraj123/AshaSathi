package org.arogyasathi.app.data

import android.content.Context
import org.arogyasathi.app.agent.PrecautionCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

data class LocalTask(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val dueDate: String = LocalDate.now().toString(),
    val completed: Boolean = false,
    val reminderEpochMs: Long? = null,
    val precautionCategory: PrecautionCategory? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Lightweight offline JSON store for personal ASHA tasks and reminders inside Arogyasathi.
 * Persists atomically under `filesDir/tasks/local_tasks.json`.
 */
class LocalTaskStore(context: Context) {
    private val file = File(context.filesDir, "tasks/local_tasks.json")
    private val lock = Any()

    fun getAll(): List<LocalTask> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val catName = o.optString("precaution_category", "")
                    add(
                        LocalTask(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            dueDate = o.optString("due_date", LocalDate.now().toString()),
                            completed = o.optBoolean("completed", false),
                            reminderEpochMs = if (o.has("reminder_epoch_ms") && !o.isNull("reminder_epoch_ms")) {
                                o.optLong("reminder_epoch_ms")
                            } else {
                                null
                            },
                            precautionCategory = PrecautionCategory.entries.firstOrNull { it.name == catName },
                            updatedAtMs = o.optLong("updated_at_ms", System.currentTimeMillis()),
                        )
                    )
                }
            }.sortedWith(compareBy<LocalTask> { it.completed }.thenBy { it.dueDate }.thenByDescending { it.updatedAtMs })
        }.getOrDefault(emptyList())
    }

    fun upsert(task: LocalTask): List<LocalTask> = synchronized(lock) {
        val current = getAll().toMutableList()
        val idx = current.indexOfFirst { it.id == task.id }
        if (idx >= 0) current[idx] = task else current.add(0, task)
        save(current)
        current.sortedWith(compareBy<LocalTask> { it.completed }.thenBy { it.dueDate }.thenByDescending { it.updatedAtMs })
    }

    fun delete(id: String): List<LocalTask> = synchronized(lock) {
        val next = getAll().filterNot { it.id == id }
        save(next)
        next
    }

    private fun save(tasks: List<LocalTask>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        for (t in tasks) {
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("due_date", t.dueDate)
                    put("completed", t.completed)
                    if (t.reminderEpochMs != null) put("reminder_epoch_ms", t.reminderEpochMs)
                    if (t.precautionCategory != null) put("precaution_category", t.precautionCategory.name)
                    put("updated_at_ms", t.updatedAtMs)
                }
            )
        }
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }
}
