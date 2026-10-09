package com.qurangarden.app.reminders

import android.annotation.SuppressLint
import android.content.Context
import java.time.LocalDate
import java.util.UUID
import org.json.JSONObject

internal data class DeviceHabitReminder(
    val anchorId: String,
    val childId: String,
    val clockMinutes: Int,
    val generation: String,
    val lastNotifiedDate: LocalDate? = null,
) {
    init {
        require(UUID.fromString(anchorId).toString() == anchorId)
        require(UUID.fromString(childId).toString() == childId)
        require(UUID.fromString(generation).toString() == generation)
        require(clockMinutes in 0..1439)
    }
}

/** Device opt-in only. No labels, child names, progress, credentials or synced consent. */
internal class HabitReminderStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun get(childId: String, anchorId: String): DeviceHabitReminder? =
        decode(preferences.getString(key(childId, anchorId), null), childId, anchorId)

    fun all(): List<DeviceHabitReminder> = preferences.all.mapNotNull { (key, value) ->
        if (key.startsWith(PREFIX) && value is String) {
            val owner = key.removePrefix(PREFIX).split(':', limit = 2)
            if (owner.size == 2) decode(value, owner[0], owner[1]) else null
        } else null
    }

    // KTX edit(commit = true) returns Unit; consent needs the checked durable commit result.
    @SuppressLint("UseKtx")
    fun save(record: DeviceHabitReminder): Boolean = preferences.edit().putString(key(record.childId, record.anchorId),
        JSONObject().put("version", 1).put("anchor", record.anchorId).put("child", record.childId)
            .put("minutes", record.clockMinutes).put("generation", record.generation)
            .put("lastDate", record.lastNotifiedDate?.toString() ?: JSONObject.NULL).toString()).commit()

    // Retain commit's Boolean so a failed durable opt-out cannot be reported as saved.
    @SuppressLint("UseKtx")
    fun remove(childId: String, anchorId: String): Boolean = preferences.edit().remove(key(childId, anchorId)).commit()

    private fun decode(value: String?, childId: String, anchorId: String): DeviceHabitReminder? = try {
        if (value == null) null else JSONObject(value).takeIf { it.getInt("version") == 1 }?.let {
            require(it.getString("anchor") == anchorId)
            require(it.getString("child") == childId)
            DeviceHabitReminder(anchorId, childId, it.getInt("minutes"),
                it.getString("generation"), if (it.isNull("lastDate")) null else LocalDate.parse(it.getString("lastDate")))
        }
    } catch (_: RuntimeException) {
        null // Malformed data cannot activate a reminder.
    } catch (_: org.json.JSONException) {
        null
    }

    private fun key(childId: String, anchorId: String): String {
        require(UUID.fromString(childId).toString() == childId)
        require(UUID.fromString(anchorId).toString() == anchorId)
        return "$PREFIX$childId:$anchorId"
    }

    companion object {
        const val FILE = "device-habit-reminders"
        private const val PREFIX = "anchor:"
        // Notification delivery and consent changes share one lock across all scheduler/worker instances.
        val LOCK = Any()
    }
}
