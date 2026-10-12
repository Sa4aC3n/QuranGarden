package com.qurangarden.app.reminders

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class HabitReminderStoreTest {
    private lateinit var context: Context
    private lateinit var store: HabitReminderStore
    private val anchor = "12345678-abcd-4abc-8def-123456789abc"
    private val child = "22345678-abcd-4abc-8def-123456789abc"
    private val generation = "32345678-abcd-4abc-8def-123456789abc"

    @Before fun prepare() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(HabitReminderStore.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        store = HabitReminderStore(context)
    }

    @Test fun noStoredConsentMeansNoActiveReminder() {
        assertNull(store.get(child, anchor))
        assertTrue(store.all().isEmpty())
    }

    @Test fun explicitDeviceConsentAndDeliveryDateSurviveRecreation() {
        val record = record().copy(lastNotifiedDate = LocalDate.parse("2026-10-09"))
        assertTrue(store.save(record))
        assertEquals(record, HabitReminderStore(context).get(child, anchor))
    }

    @Test fun disablingOneAnchorLeavesAnotherDeviceOptInIntact() {
        val second = record().copy(anchorId = "42345678-abcd-4abc-8def-123456789abc")
        store.save(record())
        store.save(second)
        assertTrue(store.remove(child, anchor))
        assertNull(store.get(child, anchor))
        assertEquals(second, store.get(child, second.anchorId))
    }

    @Test fun malformedMetadataDoesNotBecomeNotificationConsent() {
        writeRaw("not-json")
        assertNull(store.get(child, anchor))
        assertTrue(store.all().isEmpty())
    }

    @Test fun metadataFromAnUnsupportedVersionFailsClosed() {
        store.save(record())
        val raw = readRaw().put("version", 99)
        writeRaw(raw.toString())
        assertNull(store.get(child, anchor))
    }

    @Test fun identityMismatchFailsClosed() {
        store.save(record())
        val raw = readRaw().put("anchor", "42345678-abcd-4abc-8def-123456789abc")
        writeRaw(raw.toString())
        assertNull(store.get(child, anchor))
    }

    @Test fun outOfBoundsClockTimeFailsClosed() {
        store.save(record())
        val raw = readRaw().put("minutes", 1440)
        writeRaw(raw.toString())
        assertNull(store.get(child, anchor))
    }

    @Test fun onlyPseudonymousSchedulingMetadataIsStored() {
        store.save(record())
        val raw = readRaw()
        assertEquals(setOf("version", "anchor", "child", "minutes", "generation", "lastDate"),
            raw.keys().asSequence().toSet())
    }

    @Test fun sameAnchorUuidInAnotherChildDoesNotShareConsent() {
        val another = record().copy(childId = "52345678-abcd-4abc-8def-123456789abc")
        store.save(record())
        assertNull(store.get(another.childId, anchor))
        store.save(another)
        assertTrue(store.remove(child, anchor))
        assertEquals(another, store.get(another.childId, anchor))
    }

    private fun record() = DeviceHabitReminder(anchor, child, 9 * 60, generation)
    private fun readRaw() = JSONObject(context.getSharedPreferences(HabitReminderStore.FILE,
        Context.MODE_PRIVATE).getString("anchor:$child:$anchor", null))
    private fun writeRaw(value: String) {
        context.getSharedPreferences(HabitReminderStore.FILE, Context.MODE_PRIVATE).edit()
            .putString("anchor:$child:$anchor", value).commit()
    }
}
