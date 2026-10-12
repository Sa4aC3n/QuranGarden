package com.qurangarden.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Reevaluate already opted-in local reminders after system wall-clock changes; never opt in. */
class HabitReminderTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_BOOT_COMPLETED)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                HabitReminderScheduler(context).refreshSchedules()
            } catch (_: RuntimeException) {
                // Optional reminders fail quietly. Existing jobs recheck consent and the local zone.
            } finally {
                pending.finish()
            }
        }
    }
}
