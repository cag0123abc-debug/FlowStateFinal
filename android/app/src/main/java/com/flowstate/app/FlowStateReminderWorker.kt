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

    fun enable(context: Context) {
        createChannel(context)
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
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
    }

    fun isEnabled(context: Context): Boolean =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWork(WORK_NAME).get()
            .any { !it.state.isFinished }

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
    override suspend fun doWork(): Result {
        return runCatching {
            FlowStateReminderScheduler.createChannel(applicationContext)
            val dao = FlowStateDatabaseProvider.get(applicationContext).flowStateDao()
            val now = System.currentTimeMillis()
            val horizon = now + TimeUnit.HOURS.toMillis(24)
            val zone = ZoneId.systemDefault()
            val preferences = applicationContext.getSharedPreferences("flowstate_notifications", Context.MODE_PRIVATE)
            val today = LocalDate.now(zone).toString()

            dao.getAllItems()
                .asSequence()
                .filter { it.deletedAtMillis == null && !it.completed && it.dueAtMillis != null }
                .filter { it.dueAtMillis!! in (now - TimeUnit.HOURS.toMillis(24))..horizon }
                .forEach { item ->
                    val due = item.dueAtMillis ?: return@forEach
                    val lastSent = preferences.getString("sent_${item.id}", null)
                    if (lastSent == today) return@forEach

                    val date = Instant.ofEpochMilli(due).atZone(zone)
                    val overdue = due < now
                    val title = if (overdue) "Overdue: ${item.title}" else "Coming up: ${item.title}"
                    val time = if (overdue) {
                        "This item is past due."
                    } else {
                        "Due ${date.toLocalDate()} at ${date.toLocalTime().toString().take(5)}."
                    }
                    FlowStateReminderScheduler.notify(
                        applicationContext,
                        item.id,
                        title,
                        "${item.section.replaceFirstChar { it.uppercase() }} · $time"
                    )
                    preferences.edit().putString("sent_${item.id}", today).apply()
                }
            Result.success()
        }.getOrElse { Result.retry() }
    }
}
