package com.flowstate.app.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Date

/**
 * Imports the JSON backup produced by the existing FlowState web app.
 * Raw JSON is retained per record so fields not yet surfaced by the native
 * interface (recurrence rules, reminders, transcripts, custom metadata, etc.)
 * are not lost during the native migration.
 */
class FlowStateBackupImporter(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val database = FlowStateDatabaseProvider.get(context)
    private val dao = database.flowStateDao()

    data class ImportSummary(val items: Int, val classes: Int)

    suspend fun importBackup(uri: Uri): ImportSummary {
        val jsonText = resolver.openInputStream(uri)?.use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
        } ?: error("Android could not open that backup file.")
        return importBackupJson(jsonText)
    }

    suspend fun importBackupFile(file: java.io.File): ImportSummary =
        importBackupJson(file.readText(Charsets.UTF_8))

    private suspend fun importBackupJson(jsonText: String): ImportSummary {
        val root = JSONObject(jsonText)
        val itemArray = root.optJSONArray("items")
            ?: error("This doesn't look like a FlowState backup: its items list is missing.")

        val items = (0 until itemArray.length()).mapNotNull { index ->
            val item = itemArray.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").takeIf { it.isNotBlank() }
                ?: "legacy-item-$index"
            val due = parseDate(item.opt("due"))
            val created = parseDate(item.opt("created"))
            FlowItemEntity(
                id = id,
                title = item.optString("title", "Untitled"),
                type = item.optString("type", "task"),
                section = item.optString("cat", "personal"),
                dueAtMillis = due,
                completed = item.optBoolean("done", false),
                createdAtMillis = created,
                updatedAtMillis = parseDate(item.opt("lastEdited")) ?: System.currentTimeMillis(),
                legacyJson = item.toString(),
                deletedAtMillis = parseDate(item.opt("deletedAtMillis"))
            )
        }

        val classArray = root.optJSONArray("classes") ?: JSONArray()
        val classes = (0 until classArray.length()).mapNotNull { index ->
            val value = classArray.optJSONObject(index) ?: return@mapNotNull null
            val id = value.optString("id").takeIf { it.isNotBlank() }
                ?: "legacy-class-$index"
            FlowClassEntity(
                id = id,
                name = value.optString("name", "Class"),
                sortOrder = value.optInt("order", index),
                legacyJson = value.toString()
            )
        }

        // Import is additive/upsert-based and committed atomically.
        database.withTransaction {
            dao.upsertItems(items)
            dao.upsertClasses(classes)
            dao.putMetadata(FlowMetadataEntity("legacy_settings", root.optJSONObject("settings")?.toString() ?: "{}"))
            // Merge unknown top-level legacy fields so an additive restore never discards
            // data from another backup that the native app has not migrated yet.
            val mergedLegacy = runCatching {
                dao.getMetadata("legacy_backup_full_json")?.value?.let { JSONObject(it) }
            }.getOrNull() ?: JSONObject()
            val incomingKeys = root.keys()
            val canonicalKeys = setOf("items", "classes", "settings", "scheduleTemplates", "nativePreferences")
            while (incomingKeys.hasNext()) {
                val key = incomingKeys.next()
                if (key !in canonicalKeys) mergedLegacy.put(key, root.opt(key))
            }
            dao.putMetadata(FlowMetadataEntity("legacy_backup_full_json", mergedLegacy.toString()))
            root.optJSONArray("scheduleTemplates")?.let { templates ->
                dao.putMetadata(FlowMetadataEntity("schedule_templates", templates.toString()))
            }
            dao.putMetadata(FlowMetadataEntity("legacy_backup_imported_at", Date().time.toString()))
        }
        FlowStatePreferencesBackup.restore(appContext, root.optJSONObject("nativePreferences"))
        return ImportSummary(items.size, classes.size)
    }

    private fun parseDate(value: Any?): Long? = when (value) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: runCatching {
            java.time.Instant.parse(value).toEpochMilli()
        }.getOrNull() ?: runCatching {
            java.time.LocalDateTime.parse(value).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
        else -> null
    }
}
