package com.flowstate.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.flowstate.app.data.FlowStateDatabaseProvider
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

internal object FlowStateReminderScheduler {
    private const val WORK_NAME = "flowstate-smart-reminders"
    private const val CHANNEL_ID = "flowstate_deadlines"
    private fun preferences(context: Context) =
        context.getSharedPreferences("flowstate_notifications", Context.MODE_PRIVATE)

    fun enable(context: Context, leadHours: Int = 24, morningBriefing: Boolean = false) {
        createChannel(context)
        preferences(context).edit()
            .putBoolean("smart_reminders_enabled", true)
            .putInt("lead_hours", leadHours.coerceIn(1, 48))
            .putBoolean("morning_briefing", morningBriefing)
            .apply()
        val request = PeriodicWorkRequestBuilder<FlowStateReminderWorker>(15, TimeUnit.MINUTES)
            .addTag(WORK_NAME)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun disable(context: Context) {
        preferences(context).edit().putBoolean("smart_reminders_enabled", false).apply()
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
    }

    fun isEnabled(context: Context): Boolean =
        preferences(context).getBoolean("smart_reminders_enabled", false)

    fun leadHours(context: Context): Int = preferences(context).getInt("lead_hours", 24).coerceIn(1, 48)
    fun morningBriefing(context: Context): Boolean = preferences(context).getBoolean("morning_briefing", false)

    internal fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "FlowState deadlines",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Upcoming assignments, events and overdue work"
                }
            )
        }
    }

    internal fun notify(context: Context, id: String, title: String, message: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            id.hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_flowstate)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id.hashCode(), notification) }
    }
}

internal class FlowStateReminderWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = runCatching {
        val preferences = applicationContext.getSharedPreferences("flowstate_notifications", Context.MODE_PRIVATE)
        if (!preferences.getBoolean("smart_reminders_enabled", false)) return Result.success()

        FlowStateReminderScheduler.createChannel(applicationContext)
        val dao = FlowStateDatabaseProvider.get(applicationContext).flowStateDao()
        val allItems = dao.getAllItems().filter { it.deletedAtMillis == null && !it.completed }
        val now = System.currentTimeMillis()
        val leadHours = preferences.getInt("lead_hours", 24).coerceIn(1, 48)
        val horizon = now + TimeUnit.HOURS.toMillis(leadHours.toLong())
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone).toString()
        val fromDateTime = Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()
        val throughDateTime = fromDateTime.plusHours(leadHours.toLong())

        allItems.forEach { item ->
            val raw = runCatching { org.json.JSONObject(item.legacyJson) }.getOrNull()
            val recurring = raw?.let { com.flowstate.app.data.RecurringSeries.fromLegacyJson(it) }
            if (recurring?.rule != null) {
                recurring.occurrences(fromDateTime, throughDateTime, maxGenerated = 250).forEach occurrenceLoop@ { occurrence ->
                    val due = occurrence.dateTime.atZone(zone).toInstant().toEpochMilli()
                    val notificationKey = "${item.id}_${occurrence.originalDate}"
                    if (due !in now..horizon || preferences.getString("sent_$notificationKey", null) == today) return@occurrenceLoop
                    FlowStateReminderScheduler.notify(
                        applicationContext,
                        notificationKey,
                        "Coming up: ${item.title}",
                        "${item.section.replaceFirstChar { it.uppercase() }} · Due ${occurrence.dateTime.toLocalDate()} at ${occurrence.dateTime.toLocalTime().toString().take(5)}."
                    )
                    preferences.edit().putString("sent_$notificationKey", today).apply()
                }
            } else {
                val due = item.dueAtMillis ?: return@forEach
                if (due !in (now - TimeUnit.HOURS.toMillis(24))..horizon) return@forEach
                val notificationKey = item.id
                if (preferences.getString("sent_$notificationKey", null) == today) return@forEach
                val date = Instant.ofEpochMilli(due).atZone(zone)
                val overdue = due < now
                FlowStateReminderScheduler.notify(
                    applicationContext,
                    notificationKey,
                    if (overdue) "Overdue: ${item.title}" else "Coming up: ${item.title}",
                    "${item.section.replaceFirstChar { it.uppercase() }} · " +
                        if (overdue) "This item is past due." else "Due ${date.toLocalDate()} at ${date.toLocalTime().toString().take(5)}."
                )
                preferences.edit().putString("sent_$notificationKey", today).apply()
            }
        }

        if (preferences.getBoolean("morning_briefing", false)) {
            val localTime = java.time.LocalTime.now(zone)
            val briefingSent = preferences.getString("morning_briefing_sent", null)
            if (!localTime.isBefore(java.time.LocalTime.of(7, 0)) &&
                localTime.isBefore(java.time.LocalTime.of(9, 0)) && briefingSent != today
            ) {
                val startOfDay = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
                val endOfDay = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val dueToday = allItems.count { it.dueAtMillis?.let { due -> due in startOfDay until endOfDay } == true }
                val overdue = allItems.count { it.dueAtMillis?.let { due -> due < startOfDay } == true }
                FlowStateReminderScheduler.notify(
                    applicationContext,
                    "morning-$today",
                    "Your FlowState morning briefing",
                    "$dueToday items due today · $overdue overdue. Open FlowState to review your priorities."
                )
                preferences.edit().putString("morning_briefing_sent", today).apply()
            }
        }
        Result.success()
    }.getOrElse { Result.retry() }
}
