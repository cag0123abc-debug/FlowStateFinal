package com.flowstate.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.flowstate.app.data.FlowStateDatabaseProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal object FlowStateAutoBackupScheduler {
    private const val WORK_NAME = "flowstate-automatic-backup"

    fun ensureScheduled(context: Context) {
        val manager = WorkManager.getInstance(context.applicationContext)
        val periodic = PeriodicWorkRequestBuilder<FlowStateAutoBackupWorker>(24, TimeUnit.HOURS).build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, periodic)
        val schedulerPreferences = context.getSharedPreferences("flowstate_auto_backup_scheduler", Context.MODE_PRIVATE)
        if (!schedulerPreferences.getBoolean("initial_backup_queued", false)) {
            manager.enqueueUniqueWork(
                "$WORK_NAME-initial",
                androidx.work.ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<FlowStateAutoBackupWorker>().build()
            )
            schedulerPreferences.edit().putBoolean("initial_backup_queued", true).apply()
        }
    }

    fun disable(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork("$WORK_NAME-initial")
    }
}

internal class FlowStateAutoBackupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = runCatching {
        val dao = FlowStateDatabaseProvider.get(applicationContext).flowStateDao()
        val allItems = dao.getAllItems()
        val classes = dao.getAllClasses()
        val root = runCatching {
            dao.getMetadata("legacy_backup_full_json")?.value?.let(::JSONObject)
        }.getOrNull() ?: JSONObject()

        val items = JSONArray()
        allItems.forEach { entity ->
            val item = runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() }
            item.put("id", entity.id)
                .put("title", entity.title)
                .put("type", entity.type)
                .put("cat", entity.section)
                .put("due", entity.dueAtMillis ?: JSONObject.NULL)
                .put("done", entity.completed)
                .put("lastEdited", entity.updatedAtMillis)
            entity.createdAtMillis?.let { item.put("created", it) }
            if (entity.deletedAtMillis != null) item.put("deletedAtMillis", entity.deletedAtMillis) else item.remove("deletedAtMillis")
            items.put(item)
        }

        val classArray = JSONArray()
        classes.forEach { entity ->
            val value = runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() }
            value.put("id", entity.id).put("name", entity.name).put("order", entity.sortOrder)
            classArray.put(value)
        }

        root.put("items", items).put("classes", classArray)
            .put("nativePreferences", com.flowstate.app.data.FlowStatePreferencesBackup.snapshot(applicationContext))
        dao.getMetadata("legacy_settings")?.value?.let { raw ->
            root.put("settings", runCatching { JSONObject(raw) }.getOrElse { JSONObject() })
        }
        dao.getMetadata("schedule_templates")?.value?.let { raw ->
            root.put("scheduleTemplates", runCatching { JSONArray(raw) }.getOrElse { JSONArray() })
        }

        val folder = File(applicationContext.filesDir, "automatic_backups").apply { mkdirs() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val target = File(folder, "flowstate-auto-$stamp.json")
        target.writeText(root.toString(2), Charsets.UTF_8)

        folder.listFiles { file -> file.isFile && file.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(10)
            ?.forEach { it.delete() }

        dao.putMetadata(com.flowstate.app.data.FlowMetadataEntity("last_auto_backup_at", System.currentTimeMillis().toString()))
        Result.success()
    }.getOrElse { Result.retry() }
}
