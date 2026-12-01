package com.flowstate.app.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter

/** Exports a native database snapshot in the original FlowState JSON shape. */
class FlowStateBackupExporter(context: Context) {
    private val appContext = context.applicationContext
    private val database = FlowStateDatabaseProvider.get(appContext)

    suspend fun exportBackup(uri: Uri): Pair<Int, Int> {
        val dao = database.flowStateDao()
        val items = dao.getAllItems()
        val classes = dao.getAllClasses()
        val metadata = dao.getMetadata("legacy_settings")?.value
        val fullLegacy = dao.getMetadata("legacy_backup_full_json")?.value
        val root = runCatching { fullLegacy?.let { JSONObject(it) } }.getOrNull() ?: JSONObject()
        root.put("nativePreferences", FlowStatePreferencesBackup.snapshot(appContext))
        dao.getMetadata("schedule_templates")?.value?.let { raw ->
            root.put("scheduleTemplates", runCatching { JSONArray(raw) }.getOrElse { JSONArray() })
        }

        val itemArray = JSONArray()
        items.forEach { entity ->
            val item = runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() }
            item.put("id", entity.id)
            item.put("title", entity.title)
            item.put("type", entity.type)
            item.put("cat", entity.section)
            item.put("due", entity.dueAtMillis ?: JSONObject.NULL)
            item.put("done", entity.completed)
            entity.createdAtMillis?.let { item.put("created", it) }
            item.put("lastEdited", entity.updatedAtMillis)
            if (entity.deletedAtMillis != null) item.put("deletedAtMillis", entity.deletedAtMillis) else item.remove("deletedAtMillis")
            itemArray.put(item)
        }

        val classArray = JSONArray()
        classes.forEach { entity ->
            val value = runCatching { JSONObject(entity.legacyJson) }.getOrElse { JSONObject() }
            value.put("id", entity.id)
            value.put("name", entity.name)
            value.put("order", entity.sortOrder)
            classArray.put(value)
        }

        root.put("items", itemArray)
        root.put("classes", classArray)
        if (!metadata.isNullOrBlank()) {
            root.put("settings", runCatching { JSONObject(metadata) }.getOrElse { JSONObject() })
        }
        val output = appContext.contentResolver.openOutputStream(uri)
            ?: error("Android could not open the selected backup destination.")
        output.use { stream ->
            OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                writer.write(root.toString(2))
            }
        }
        return items.size to classes.size
    }
}
