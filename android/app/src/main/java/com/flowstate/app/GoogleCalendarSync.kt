package com.flowstate.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.flowstate.app.data.FlowItemEntity
import com.flowstate.app.data.FlowStateDatabaseProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

data class GoogleSyncReport(
    val added: Int = 0,
    val updated: Int = 0,
    val unchanged: Int = 0,
    val conflicts: Int = 0,
    val sent: Int = 0
)

class GoogleCalendarSyncClient(context: Context, private val dao: com.flowstate.app.data.FlowStateDao) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun test(): String = withContext(Dispatchers.IO) {
        val result = post("test", JSONObject())
        result.optString("calendar")
            .ifBlank { result.optString("message") }
            .ifBlank { GoogleSyncSettings.read(appContext).calendar }
    }

    suspend fun pull(): GoogleSyncReport = withContext(Dispatchers.IO) {
        requireConfig()
        val response = post("pull", JSONObject())
        val items = response.optJSONArray("items") ?: JSONArray()
        val report = mergeRemote(items)
        GoogleSyncSettings.setLastSync(appContext, System.currentTimeMillis())
        report
    }

    /**
     * The deployed legacy Apps Script accepts one item per "upsert" request.
     * Keep this wire format compatible; it does not implement the newer bulk "push" action.
     */
    suspend fun pushAll(): GoogleSyncReport = withContext(Dispatchers.IO) {
        requireConfig()
        val local = dao.getAllItems()
            .filterNot { it.type.equals("note", true) || it.type.equals("recording", true) }
        var sent = 0
        for (entity in local) {
            val legacy = runCatching { JSONObject(entity.legacyJson) }.getOrDefault(JSONObject())
            val due = entity.dueAtMillis?.let { Instant.ofEpochMilli(it).toString() }
                ?: legacy.optString("due").takeIf { it.isNotBlank() }
            val shouldDelete = entity.deletedAtMillis != null || entity.completed || due == null
            if (shouldDelete) {
                post("delete", JSONObject().put("id", entity.id))
            } else {
                val item = JSONObject(legacy.toString())
                    .put("id", entity.id)
                    .put("title", entity.title)
                    .put("type", entity.type)
                    .put("cat", entity.section)
                    .put("due", due)
                    .put("done", entity.completed)
                    .put("updated", entity.updatedAtMillis)
                post("upsert", JSONObject().put("item", item))
            }
            sent++
        }
        GoogleSyncSettings.setLastSync(appContext, System.currentTimeMillis())
        GoogleSyncReport(sent = sent)
    }

    /** Pull first so imported Google events acquire stable IDs before outbound updates run. */
    suspend fun syncBothWays(): GoogleSyncReport = withContext(Dispatchers.IO) {
        val pulled = pull()
        val pushed = pushAll()
        GoogleSyncReport(
            added = pulled.added,
            updated = pulled.updated,
            unchanged = pulled.unchanged,
            conflicts = pulled.conflicts,
            sent = pushed.sent
        )
    }

    private fun requireConfig(): GoogleSyncConfig {
        val config = GoogleSyncSettings.read(appContext)
        check(config.configured) { "Add your Apps Script /exec URL and sync token first." }
        return config
    }

    private fun post(action: String, extra: JSONObject): JSONObject {
        val config = requireConfig()
        val body = JSONObject(extra.toString())
            .put("token", config.token)
            .put("action", action)
            .put("calendar", config.calendar)
        val request = Request.Builder()
            .url(config.endpoint)
            .post(body.toString().toRequestBody("text/plain; charset=utf-8".toMediaType()))
            .build()
        return http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            check(response.isSuccessful) { "Google sync endpoint returned HTTP ${response.code}." }
            val json = runCatching { JSONObject(text) }
                .getOrElse { throw IllegalStateException("Google sync returned an unreadable response.") }
            val accepted = json.optBoolean("ok", false) || json.optBoolean("success", false)
            check(accepted) {
                when (json.optString("error")) {
                    "unauthorized" -> "Google sync rejected the token. Check the saved token."
                    "bad_json" -> "Google sync could not read the request."
                    else -> json.optString("error")
                        .ifBlank { json.optString("message").ifBlank { "Google sync request failed." } }
                }
            }
            json
        }
    }

    private suspend fun mergeRemote(remote: JSONArray): GoogleSyncReport {
        val locals = dao.getAllItems().toMutableList()
        var added = 0
        var updated = 0
        var unchanged = 0
        var conflicts = 0
        for (index in 0 until remote.length()) {
            val item = remote.optJSONObject(index) ?: continue
            val title = item.optString("title").trim()
            if (title.isEmpty()) { unchanged++; continue }
            val uid = item.optString("uid").ifBlank { item.optString("googleId") }
            val dueText = item.optString("due").ifBlank { item.optString("start") }
            val dueMillis = parseDate(dueText)
            val remoteUpdated = item.optLong("updated", 0L)
            val match = locals.firstOrNull { local ->
                val legacy = runCatching { JSONObject(local.legacyJson) }.getOrDefault(JSONObject())
                val localUid = legacy.optString("googleId").ifBlank { legacy.optString("uid") }
                (uid.isNotBlank() && localUid == uid) ||
                    (uid.isNotBlank().not() && localUid.isBlank() &&
                        local.title.trim().equals(title, true) &&
                        local.dueAtMillis?.let { dueMillis != null && kotlin.math.abs(it - dueMillis) < 60_000L } == true)
            }
            if (match == null) {
                val id = "google-" + (uid.ifBlank { UUID.randomUUID().toString() })
                val now = System.currentTimeMillis()
                val legacy = JSONObject()
                    .put("id", id).put("title", title)
                    .put("type", item.optString("type", "event"))
                    .put("cat", item.optString("cat", "personal"))
                    .put("due", dueText).put("body", item.optString("body", ""))
                    .put("googleId", uid).put("uid", uid)
                    .put("source", item.optString("source", "google")).put("calendar", item.optString("calendar", ""))
                    .put("end", item.optString("end", ""))
                    .put("recurring", item.optBoolean("recurring", false))
                    .put("updated", if (remoteUpdated > 0) remoteUpdated else now)
                if (item.has("repeat")) legacy.put("repeat", item.opt("repeat"))
                val entity = FlowItemEntity(
                    id = id,
                    title = title,
                    type = item.optString("type", "event"),
                    section = item.optString("cat", "personal"),
                    dueAtMillis = dueMillis,
                    completed = false,
                    createdAtMillis = now,
                    updatedAtMillis = if (remoteUpdated > 0) remoteUpdated else now,
                    legacyJson = legacy.toString()
                )
                dao.upsertItem(entity)
                locals.add(entity)
                added++
            } else {
                if (remoteUpdated > 0 && match.updatedAtMillis > remoteUpdated) {
                    conflicts++
                    continue
                }
                val legacy = runCatching { JSONObject(match.legacyJson) }.getOrDefault(JSONObject())
                legacy.put("title", title)
                    .put("due", dueText)
                    .put("googleId", uid.ifBlank { legacy.optString("googleId") })
                    .put("uid", uid.ifBlank { legacy.optString("uid") })
                    .put("source", item.optString("source", "google"))
                    .put("calendar", item.optString("calendar", legacy.optString("calendar")))
                    .put("end", item.optString("end", legacy.optString("end")))
                    .put("recurring", item.optBoolean("recurring", legacy.optBoolean("recurring", false)))
                if (item.has("body")) legacy.put("body", item.optString("body"))
                if (item.has("repeat")) legacy.put("repeat", item.opt("repeat"))
                val entity = match.copy(
                    title = title,
                    type = item.optString("type", match.type),
                    dueAtMillis = dueMillis ?: match.dueAtMillis,
                    updatedAtMillis = if (remoteUpdated > 0) remoteUpdated else System.currentTimeMillis(),
                    legacyJson = legacy.toString()
                )
                dao.upsertItem(entity)
                locals[locals.indexOfFirst { it.id == match.id }] = entity
                updated++
            }
        }
        return GoogleSyncReport(added = added, updated = updated, unchanged = unchanged, conflicts = conflicts)
    }

    private fun toRemoteJson(entity: FlowItemEntity, calendar: String): JSONObject? {
        val legacy = runCatching { JSONObject(entity.legacyJson) }.getOrDefault(JSONObject())
        val due = entity.dueAtMillis?.let { Instant.ofEpochMilli(it).toString() }
            ?: legacy.optString("due").takeIf { it.isNotBlank() }
            ?: return null
        return JSONObject()
            .put("id", entity.id)
            .put("title", entity.title)
            .put("type", entity.type)
            .put("cat", entity.section)
            .put("due", due)
            .put("body", legacy.optString("body", ""))
            .put("calendar", legacy.optString("calendar", calendar))
            .put("repeat", legacy.opt("repeat").takeUnless { it == null || it == JSONObject.NULL } ?: JSONObject.NULL)
            .put("uid", legacy.optString("googleId").ifBlank { legacy.optString("uid") })
            .put("updated", entity.updatedAtMillis)
    }

    private fun parseDate(value: String): Long? {
        if (value.isBlank()) return null
        value.toLongOrNull()?.let { return it }
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()?.let { return it }
        return runCatching {
            LocalDateTime.parse(value.take(19)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }
}

/** WorkManager's 15-minute minimum is used for reliable background pulls/pushes. */
class GoogleSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val config = GoogleSyncSettings.read(applicationContext)
        if (!config.enabled || !config.configured) return Result.success()
        return runCatching {
            val dao = FlowStateDatabaseProvider.get(applicationContext).flowStateDao()
            GoogleCalendarSyncClient(applicationContext, dao).syncBothWays()
            Result.success()
        }.getOrElse { Result.retry() }
    }
}

object GoogleSyncScheduler {
    private const val UNIQUE_WORK = "flowstate-google-calendar-sync"

    fun update(context: Context) {
        val config = GoogleSyncSettings.read(context)
        val manager = WorkManager.getInstance(context)
        if (!config.enabled || !config.configured) {
            manager.cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<GoogleSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        manager.enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
