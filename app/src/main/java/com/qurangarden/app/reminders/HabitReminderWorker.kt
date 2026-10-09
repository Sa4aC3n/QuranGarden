package com.qurangarden.app.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.qurangarden.app.MainActivity
import com.qurangarden.app.R
import com.qurangarden.app.feature.AppPreferences
import com.qurangarden.core.reminders.HabitReminderOccurrence
import com.qurangarden.core.reminders.HabitReminderSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Local generic notification only: no network, progress writes, private child content or autoplay. */
class HabitReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val anchorId = inputData.getString(HabitReminderScheduler.ANCHOR_ID) ?: return@withContext Result.failure()
        val childId = inputData.getString(HabitReminderScheduler.CHILD_ID) ?: return@withContext Result.failure()
        val generation = inputData.getString(HabitReminderScheduler.GENERATION) ?: return@withContext Result.failure()
        val occurrence = try {
            HabitReminderOccurrence(LocalDate.parse(inputData.getString(HabitReminderScheduler.LOCAL_DATE)),
                Instant.ofEpochMilli(inputData.getLong(HabitReminderScheduler.SCHEDULED_AT, -1)),
                checkNotNull(inputData.getString(HabitReminderScheduler.ZONE_ID)))
        } catch (_: RuntimeException) {
            return@withContext Result.failure()
        }
        val store = HabitReminderStore(applicationContext)
        val scheduler = HabitReminderScheduler(applicationContext)
        val initial = try {
            synchronized(HabitReminderStore.LOCK) { store.get(childId, anchorId) }
        } catch (_: IllegalArgumentException) {
            return@withContext Result.failure()
        } ?: return@withContext Result.success()
        if (initial.generation != generation) return@withContext Result.success()
        val language = AppPreferences(applicationContext).read().language
        val localizedContext = applicationContext.createConfigurationContext(
            Configuration(applicationContext.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) })
        val workContext = coroutineContext
        synchronized(HabitReminderStore.LOCK) {
            workContext.ensureActive()
            val current = store.get(childId, anchorId) ?: return@synchronized
            if (current.generation != generation) return@synchronized
            // Read the current owned Room record immediately before delivery, not a saved worker copy.
            val savedAnchor = scheduler.readAnchor(current.childId, anchorId)
            val minutes = savedAnchor?.clockMinutes?.takeIf { it in 0..1439 }
            if (savedAnchor?.enabled != true || minutes == null) {
                check(store.remove(childId, anchorId)) { "Reminder preference could not be saved." }
                return@synchronized
            }
            if (minutes != current.clockMinutes) {
                val updated = current.copy(clockMinutes = minutes, generation = UUID.randomUUID().toString())
                if (store.save(updated)) scheduler.enqueue(updated, ExistingWorkPolicy.APPEND_OR_REPLACE)
                return@synchronized
            }
            val now = Instant.now()
            workContext.ensureActive()
            if (scheduler.notificationsAllowed() &&
                HabitReminderSchedule.shouldNotify(occurrence, now, ZoneId.systemDefault(), current.lastNotifiedDate)) {
                // Persist first so process recreation cannot duplicate a notification for this local day.
                if (store.save(current.copy(lastNotifiedDate = occurrence.localDate))) {
                    notifyGently(localizedContext, childId, anchorId)
                }
            }
            val latest = store.get(childId, anchorId) ?: return@synchronized
            workContext.ensureActive()
            // Append after this work, rather than replacing/cancelling the currently running worker.
            scheduler.enqueue(latest, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        Result.success()
    }

    private fun notifyGently(context: Context, childId: String, anchorId: String) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        HabitReminderScheduler(context).ensureChannel()
        if (manager.getNotificationChannel(HabitReminderScheduler.CHANNEL_ID)?.importance ==
            NotificationManager.IMPORTANCE_NONE) return
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, HabitReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_habit_reminder)
            .setContentTitle(context.getString(R.string.habit_reminder_title))
            .setContentText(context.getString(R.string.habit_reminder_body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setLocalOnly(true)
            .build()
        try {
            manager.notify(HabitReminderScheduler.notificationId(childId, anchorId), notification)
        } catch (_: SecurityException) {
            // Permission can be revoked between checking and delivering. Never request it in a worker.
        }
    }
}
