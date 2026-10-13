package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.*
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GardenCustomizationRepositoryTest {
    private lateinit var database: QuranGardenDatabase
    private lateinit var family: QuranGardenRepository
    private lateinit var decorations: GardenCustomizationRepository
    private val at = Instant.parse("2030-01-01T00:00:00Z")
    @Before fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        family = QuranGardenRepository(database); decorations = GardenCustomizationRepository(database)
    }
    @After fun close() { database.close() }
    private suspend fun child() = family.createChild("Seed", AgeBand.AGES_7_TO_9).id
    private suspend fun earn(child: String) {
        listOf(at, at.plusMillis(1), at.plusSeconds(86_400).plusMillis(1)).forEachIndexed { i, time ->
            family.recordRecall(RecallEvidence("earn-$child-$i", ProgressKey(ChildId.parse(child), AyahKey(1, 1)),
                true, true, true, time))
        }
    }
    private suspend fun refuses(block: suspend () -> Any?) {
        try { block(); fail("Unavailable or stale decoration must fail") }
        catch (_: IllegalArgumentException) { } catch (_: IllegalStateException) { }
    }
    @Test fun absentSelectionIsHonestAndOnlyActualOwnedEarnedDecorationCanBeSelected() = runBlocking {
        val a = child(); val b = child(); earn(a)
        assertNull(decorations.customization(a))
        refuses { decorations.selectCustomization(b, "verified-ayahs-1", at.plusSeconds(90_000)) { } }
        refuses { decorations.selectCustomization(a, "verified-ayahs-3", at.plusSeconds(90_000)) { } }
        refuses { decorations.selectCustomization(a, "invented", at.plusSeconds(90_000)) { } }
        assertEquals("verified-ayahs-1", decorations.selectCustomization(a, "verified-ayahs-1", at.plusSeconds(90_000)) { })
        assertEquals("verified-ayahs-1", decorations.customization(a)); assertNull(decorations.customization(b))
        assertEquals(3, ParentRewardRepository(database).wallet(a).totalEarnedStars)
    }
    @Test fun explicitClearIsTrackedAndDoesNotChangeLearningUnlocksOrWallet() = runBlocking {
        val child = child(); earn(child)
        val unlocks = database.dao().listUnlocks(child).map { it.ruleId }
        decorations.selectCustomization(child, "verified-ayahs-1", at.plusSeconds(90_000)) { }
        decorations.selectCustomization(child, null, at.plusSeconds(90_001)) { }
        assertNull(decorations.customization(child))
        assertNotNull(database.gardenCustomizationDao().selection(child))
        assertEquals(unlocks, database.dao().listUnlocks(child).map { it.ruleId })
        assertEquals(3, ParentRewardRepository(database).wallet(child).totalEarnedStars)
        assertFalse(database.syncDao().revisions().single { it.kind == "GARDEN_CUSTOMIZATION" }.deleted)
    }
    @Test fun guardRevocationRollsBackChoiceAndClockAndEqualRevisionCannotChangePayload() = runBlocking {
        val child = child(); earn(child)
        val sequence = database.syncDao().identity().sequence
        var checks = 0
        refuses { decorations.selectCustomization(child, "verified-ayahs-1", at.plusSeconds(90_000)) { check(++checks == 1) } }
        assertNull(database.gardenCustomizationDao().selection(child))
        assertEquals(sequence, database.syncDao().identity().sequence)
        decorations.selectCustomization(child, "verified-ayahs-1", at.plusSeconds(90_000)) { }
        refuses { decorations.selectCustomization(child, null, at.plusSeconds(90_000)) { } }
        assertEquals("verified-ayahs-1", decorations.customization(child))
    }
    @Test fun deletedChildCascadeRetainsExplicitDeletionRevisionAndNoOrphanSelectionCanBeCreated() = runBlocking {
        val child = child(); earn(child)
        decorations.selectCustomization(child, "verified-ayahs-1", at.plusSeconds(90_000)) { }
        family.deleteChild(child)
        assertNull(database.gardenCustomizationDao().selection(child))
        assertTrue(database.syncDao().revisions().single { it.kind == "GARDEN_CUSTOMIZATION" }.deleted)
        refuses { decorations.selectCustomization(child, null, at.plusSeconds(90_001)) { } }
    }

    @Test fun clockRollbackRejectsCosmeticWriteAndReloadsDurableChoiceWithoutChangingLearning() = runBlocking {
        val child = child(); earn(child)
        val future = at.plusSeconds(90_000)
        val saved = decorations.trySelectCustomization(child, "verified-ayahs-1", future) { }
        assertEquals(GardenCustomizationWriteResult.Saved("verified-ayahs-1"), saved)
        val revision = database.syncDao().identity().sequence
        val unlocks = database.dao().listUnlocks(child).map { it.ruleId }
        val rejected = decorations.trySelectCustomization(child, null, future.minusSeconds(60)) { }
        assertEquals(GardenCustomizationWriteResult.Rejected("verified-ayahs-1"), rejected)
        assertEquals("verified-ayahs-1", decorations.customization(child))
        assertEquals(revision, database.syncDao().identity().sequence)
        assertEquals(unlocks, database.dao().listUnlocks(child).map { it.ruleId })
        assertEquals(3, ParentRewardRepository(database).wallet(child).totalEarnedStars)
        assertEquals(GardenCustomizationWriteResult.Saved(null),
            decorations.trySelectCustomization(child, null, future.plusSeconds(1)) { })
    }
}
