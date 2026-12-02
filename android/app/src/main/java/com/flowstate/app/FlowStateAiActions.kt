package com.flowstate.app

import com.flowstate.app.data.FlowClassEntity
import com.flowstate.app.data.FlowItemEntity
import com.flowstate.app.data.FlowStateDao
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

data class ParsedFlowReply(
    val message: String,
    val action: JSONObject? = null
)

fun parseFlowAiReply(raw: String): ParsedFlowReply {
    val trimmed = raw.trim()
    val start = trimmed.indexOf('{')
    val end = trimmed.lastIndexOf('}')
    if (start < 0 || end <= start) {
        return ParsedFlowReply(trimmed.ifBlank { "Gemma returned an empty response. Try again." })
    }

    return runCatching {
        val parsed = JSONObject(trimmed.substring(start, end + 1))
        val message = parsed.optString("message").trim()
        if (parsed.optString("kind") == "action") {
            ParsedFlowReply(
                message = message.ifBlank { "Review the proposed FlowState change below." },
                action = parsed
            )
        } else {
            ParsedFlowReply(message.ifBlank { trimmed })
        }
    }.getOrElse {
        ParsedFlowReply(trimmed.ifBlank { "Gemma returned an empty response. Try again." })
    }
}

/**
 * Applies only the four explicitly supported item operations.
 * The caller must invoke this only after the user presses Apply.
 */
suspend fun applyFlowAiAction(
    action: JSONObject,
    dao: FlowStateDao,
    classes: List<FlowClassEntity>,
    visibleItems: List<FlowItemEntity>
): String {
    val operation = action.optString("action").lowercase()
    return when (operation) {
        "create" -> {
            val proposed = action.optJSONObject("item")
                ?: error("The proposed item was missing. Ask FlowState AI to try again.")
            val title = proposed.optString("title").trim()
            require(title.isNotBlank() && title.length <= 200) { "The item needs a title under 200 characters." }

            val type = proposed.optString("type").lowercase()
            require(type in ALLOWED_TYPES) { "FlowState can't create that item type yet." }
            val section = proposed.optString("cat").lowercase()
            require(section in ALLOWED_SECTIONS) { "Choose School, Work, DEYC or Personal for this item." }

            val dueText = nullableString(proposed, "due")
            val dueMillis = dueText?.let(::parseDue)
            if (type in DUE_REQUIRED_TYPES && dueMillis == null) {
                error("This item needs a clear due date and time before it can be created.")
            }

            if (nullableString(proposed, "rrule") != null) error("Recurring items are not enabled in this native build yet. Nothing was created.")
            if ((proposed.optJSONArray("reminders")?.length() ?: 0) > 0) error("Reminder notifications are not enabled in this native build yet. Nothing was created.")

            val classId = nullableString(proposed, "cls")
            if (classId != null && classes.none { it.id == classId }) {
                error("The selected class is no longer in your FlowState class list. Nothing was created.")
            }

            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val legacy = JSONObject()
                .put("id", id)
                .put("title", title)
                .put("type", type)
                .put("cat", section)
                .put("due", dueText ?: JSONObject.NULL)
                .put("done", false)
                .put("created", now)
                .put("lastEdited", now)
                .put("body", proposed.optString("body", ""))
                .put("cls", classId ?: JSONObject.NULL)
                .put("priority", proposed.optString("priority", "normal"))
                .put("rrule", nullableString(proposed, "rrule") ?: JSONObject.NULL)
            proposed.optJSONArray("reminders")?.let { legacy.put("reminders", it) }

            dao.upsertItem(
                FlowItemEntity(
                    id = id,
                    title = title,
                    type = type,
                    section = section,
                    dueAtMillis = dueMillis,
                    completed = false,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                    legacyJson = legacy.toString()
                )
            )
            "Created “$title” in $section."
        }

        "update" -> {
            val id = action.optString("id").trim()
            require(id.isNotBlank()) { "The proposed edit didn't identify an existing item." }
            require(visibleItems.any { it.id == id }) { "That item was not in the current FlowState context. Nothing was changed." }
            val existing = dao.getItem(id) ?: error("I couldn't find that item in your FlowState data. Nothing was changed.")
            val fields = action.optJSONObject("fields") ?: error("The proposed edit had no fields to update.")
            val legacy = runCatching { JSONObject(existing.legacyJson) }.getOrElse { JSONObject() }
            var title = existing.title
            var section = existing.section
            var dueMillis = existing.dueAtMillis
            var changed = false

            if (fields.has("title")) {
                title = fields.optString("title").trim()
                require(title.isNotBlank() && title.length <= 200) { "The new title must be under 200 characters." }
                legacy.put("title", title)
                changed = true
            }
            if (fields.has("body")) {
                legacy.put("body", fields.optString("body"))
                changed = true
            }
            if (fields.has("due")) {
                val dueText = nullableString(fields, "due")
                dueMillis = dueText?.let(::parseDue)
                if (existing.type in DUE_REQUIRED_TYPES && dueMillis == null) error("This item still needs a due date. Nothing was changed.")
                legacy.put("due", dueText ?: JSONObject.NULL)
                changed = true
            }
            if (fields.has("cat")) {
                section = fields.optString("cat").lowercase()
                require(section in ALLOWED_SECTIONS) { "Choose School, Work, DEYC or Personal for this item." }
                legacy.put("cat", section)
                changed = true
            }
            if (fields.has("cls")) {
                val classId = nullableString(fields, "cls")
                if (classId != null && classes.none { it.id == classId }) {
                    error("The selected class is not in your FlowState class list.")
                }
                legacy.put("cls", classId ?: JSONObject.NULL)
                changed = true
            }
            if (fields.has("priority")) {
                legacy.put("priority", fields.optString("priority"))
                changed = true
            }
            if (fields.has("rrule") && nullableString(fields, "rrule") != null) {
                error("Recurring items are not enabled in this native build yet. Nothing was changed.")
            }
            require(changed) { "The proposed edit didn't contain any supported changes." }
            val now = System.currentTimeMillis()
            legacy.put("lastEdited", now)

            dao.upsertItem(
                existing.copy(
                    title = title,
                    section = section,
                    dueAtMillis = dueMillis,
                    updatedAtMillis = now,
                    legacyJson = legacy.toString()
                )
            )
            "Updated “$title”."
        }

        "complete" -> {
            val id = action.optString("id").trim()
            require(visibleItems.any { it.id == id }) { "That item was not in the current FlowState context. Nothing was changed." }
            val existing = dao.getItem(id) ?: error("I couldn't find that item. Nothing was changed.")
            val legacy = runCatching { JSONObject(existing.legacyJson) }.getOrElse { JSONObject() }
            legacy.put("done", true).put("lastEdited", System.currentTimeMillis())
            dao.upsertItem(existing.copy(completed = true, updatedAtMillis = System.currentTimeMillis(), legacyJson = legacy.toString()))
            "Marked “${existing.title}” as complete."
        }

        "delete" -> {
            val id = action.optString("id").trim()
            require(visibleItems.any { it.id == id }) { "That item was not in the current FlowState context. Nothing was deleted." }
            val existing = dao.getItem(id) ?: error("I couldn't find that item. Nothing was deleted.")
            dao.deleteItem(id)
            "Deleted “${existing.title}”."
        }

        else -> error("That FlowState action isn't supported yet. Nothing was changed.")
    }
}

private fun nullableString(json: JSONObject, key: String): String? {
    if (!json.has(key) || json.isNull(key)) return null
    return json.optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }
}

private fun parseDue(value: String): Long {
    val trimmed = value.trim()
    val isoNormalized = if (trimmed.length >= 16 && trimmed[10] == ' ') {
        trimmed.substring(0, 10) + "T" + trimmed.substring(11)
    } else {
        trimmed
    }
    return runCatching { Instant.parse(isoNormalized).toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(isoNormalized).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDate.parse(trimmed).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
        ?: error("I couldn't understand that date and time. Nothing was changed.")
}

private val ALLOWED_TYPES = setOf("event", "homework", "test", "note", "summary", "project", "bucket")
private val ALLOWED_SECTIONS = setOf("school", "work", "deyc", "personal")
private val DUE_REQUIRED_TYPES = setOf("event", "homework", "test", "project")
