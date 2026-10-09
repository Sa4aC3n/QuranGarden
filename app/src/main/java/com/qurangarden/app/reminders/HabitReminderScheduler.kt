package com.qurangarden.app.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.qurangarden.app.R
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.journey.HabitAnchorEntity
import com.qurangarden.core.journey.HabitAnchor
import com.qurangarden.core.reminders.HabitReminderSchedule
import java.time.Clock
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

enum class HabitReminderEnableResult {
    ENABLED, PERMISSION_REQUIRED, CLOCK_REQUIRED, ANCHOR_DISABLED, ANCHOR_MISSING, STORAGE_UNAVAILABLE
}

data class HabitReminderStatus(val optedIn: Boolean, val notificationsAllowed: Boolean)

/**
 * Optional local reminders, with an independent, explicit opt-in for every device.
 * A saved/synced clock or HabitAnchor.enabled alone never schedules a notification.
 * The parent UI owns permission prompting and passes its fresh authorization guard to enable().
 */
class HabitReminderScheduler(
    context: Context,
    private val clock: Clock = Clock.systemUTC(),
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val context = context.applicationContext
    private val store = HabitReminderStore(this.context)

    fun status(childId: String, anchorId: String): HabitReminderStatus = synchronized(HabitReminderStore.LOCK) {
        HabitReminderStatus(store.get(childId, anchorId) != null, notificationsAllowed())
    }

    fun notificationsAllowed(): Boolean {
        if (runtimePermissionRequired()) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun runtimePermissionRequired(): Boolean = Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    suspend fun enable(anchor: HabitAnchor, commitGuard: () -> Unit): HabitReminderEnableResult =
        withContext(Dispatchers.IO) {
            val saved = readAnchor(anchor.childId.toString(), anchor.id.toString())
                ?: return@withContext HabitReminderEnableResult.ANCHOR_MISSING
            if (!saved.enabled) return@withContext HabitReminderEnableResult.ANCHOR_DISABLED
            val minutes = saved.clockMinutes?.takeIf { it in 0..1439 }
                ?: return@withContext HabitReminderEnableResult.CLOCK_REQUIRED
            ensureChannel()
            if (!notificationsAllowed()) return@withContext HabitReminderEnableResult.PERMISSION_REQUIRED
            coroutineContext.ensureActive()
            val accepted = synchronized(HabitReminderStore.LOCK) {
                commitGuard()
                val previous = store.get(anchor.childId.toString(), anchor.id.toString())
                val record = DeviceHabitReminder(anchor.id.toString(), anchor.childId.toString(), minutes,
                    UUID.randomUUID().toString(), previous?.lastNotifiedDate)
                if (!store.save(record)) false else {
                    try {
                        enqueue(record, ExistingWorkPolicy.REPLACE)
                        commitGuard()
                        true
                    } catch (failure: RuntimeException) {
                        if (store.get(record.childId, record.anchorId)?.generation == record.generation) {
                            check(store.remove(record.childId, record.anchorId)) { "Reminder preference could not be saved." }
                            cancel(record.childId, record.anchorId)
                        }
                        throw failure
                    }
                }
            }
            if (accepted) HabitReminderEnableResult.ENABLED else HabitReminderEnableResult.STORAGE_UNAVAILABLE
        }

    suspend fun disable(childId: String, anchorId: String) = withContext(Dispatchers.IO) {
        synchronized(HabitReminderStore.LOCK) {
            check(store.remove(childId, anchorId)) { "Reminder preference could not be saved." }
            cancel(childId, anchorId)
        }
    }

    suspend fun disableChild(childId: String) = withContext(Dispatchers.IO) {
        require(UUID.fromString(childId).toString() == childId)
        synchronized(HabitReminderStore.LOCK) {
            store.all().filter { it.childId == childId }.forEach { record ->
                check(store.remove(record.childId, record.anchorId)) { "Reminder preference could not be saved." }
                cancel(record.childId, record.anchorId)
            }
        }
    }

    /** Call after anchor save/toggle/deletion or restore. This cannot grant new notification consent. */
    suspend fun reconcileChild(childId: String, anchors: List<HabitAnchor>) = withContext(Dispatchers.IO) {
        require(UUID.fromString(childId).toString() == childId)
        require(anchors.all { it.childId.toString() == childId })
        val byId = anchors.associateBy { it.id.toString() }
        synchronized(HabitReminderStore.LOCK) {
            store.all().filter { it.childId == childId }.forEach { record ->
                val anchor = byId[record.anchorId]
                val time = anchor?.optionalClockTime
                if (anchor?.enabled != true || time == null) {
                    check(store.remove(record.childId, record.anchorId)) { "Reminder preference could not be saved." }
                    cancel(record.childId, record.anchorId)
                } else {
                    val minutes = time.hour * 60 + time.minute
                    if (minutes != record.clockMinutes) replaceSchedule(record.copy(clockMinutes = minutes))
                }
            }
        }
    }

    /** Time/date/timezone changes and a foreground start reevaluate existing opt-ins only. */
    suspend fun refreshSchedules() = withContext(Dispatchers.IO) {
        val database = QuranGardenDatabase.open(context)
        try {
            synchronized(HabitReminderStore.LOCK) {
                store.all().forEach { record ->
                    val anchor = if (database.dao().getChild(record.childId) == null) null else
                        database.journeyDao().listAnchors(record.childId).firstOrNull { it.id == record.anchorId }
                    val minutes = anchor?.clockMinutes?.takeIf { it in 0..1439 }
                    if (anchor?.enabled != true || minutes == null) {
                        check(store.remove(record.childId, record.anchorId)) { "Reminder preference could not be saved." }
                        cancel(record.childId, record.anchorId)
                    } else replaceSchedule(record.copy(clockMinutes = minutes))
                }
            }
        } finally {
            database.close()
        }
    }

    internal fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.habit_reminders_channel),
            NotificationManager.IMPORTANCE_LOW).apply {
            description = context.getString(R.string.habit_reminders_channel_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    internal fun enqueue(record: DeviceHabitReminder, policy: ExistingWorkPolicy) {
        val now = clock.instant()
        val occurrence = HabitReminderSchedule.next(LocalTime.of(record.clockMinutes / 60, record.clockMinutes % 60),
            now, zone(), record.lastNotifiedDate)
        val request = OneTimeWorkRequestBuilder<HabitReminderWorker>()
            .setInitialDelay(Duration.between(now, occurrence.scheduledAt).toMillis(), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ANCHOR_ID to record.anchorId, CHILD_ID to record.childId, GENERATION to record.generation,
                SCHEDULED_AT to occurrence.scheduledAt.toEpochMilli(), LOCAL_DATE to occurrence.localDate.toString(),
                ZONE_ID to occurrence.zoneId))
            .addTag(TAG)
            .addTag(childTag(record.childId))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(record.childId, record.anchorId), policy, request)
    }

    internal fun readAnchor(childId: String, anchorId: String): HabitAnchorEntity? {
        val database = QuranGardenDatabase.open(context)
        return try {
            if (database.dao().getChild(childId) == null) null else
                database.journeyDao().listAnchors(childId).firstOrNull { it.id == anchorId }
        } finally {
            database.close()
        }
    }

    private fun replaceSchedule(record: DeviceHabitReminder) {
        val updated = record.copy(generation = UUID.randomUUID().toString())
        check(store.save(updated)) { "Reminder preference could not be saved." }
        enqueue(updated, ExistingWorkPolicy.REPLACE)
    }

    private fun cancel(childId: String, anchorId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(childId, anchorId))
        context.getSystemService(NotificationManager::class.java).cancel(notificationId(childId, anchorId))
    }

    companion object {
        const val CHANNEL_ID = "gentle-habit-reminders"
        internal const val ANCHOR_ID = "anchor-id"
        internal const val CHILD_ID = "child-id"
        internal const val GENERATION = "consent-generation"
        internal const val SCHEDULED_AT = "scheduled-at"
        internal const val LOCAL_DATE = "local-date"
        internal const val ZONE_ID = "zone-id"
        internal const val TAG = "local-habit-reminders"
        internal fun workName(childId: String, anchorId: String) = "habit-reminder-$childId-$anchorId"
        internal fun childTag(childId: String) = "habit-reminder-child-$childId"
        internal fun notificationId(childId: String, anchorId: String): Int = workName(childId, anchorId).hashCode()
    }
}
