package com.qurangarden.app.journey

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.journey.*
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.QuranCatalog
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Real Room/source-catalog integration; the parent's separate mutation tests verify its grant. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PlanJourneyRepositoryTest {
    private lateinit var database: QuranGardenDatabase
    private lateinit var family: QuranGardenRepository
    private lateinit var catalog: QuranCatalog
    private val at = Instant.parse("2026-10-11T09:00:00Z")
    private val utc = ZoneId.of("UTC")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        family = QuranGardenRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }

    @After fun teardown() { database.close() }

    @Test fun storedPlanReplacesBrowserProposalsWithItsCanonicalRange() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        savePlan(child.id, start = 2, end = 6)
        val journey = journeys().today(child.id, JourneyType.MORNING, listOf(AyahKey(114, 1)))
        assertEquals(listOf(AyahKey(1, 2), AyahKey(1, 3)), newTargets(journey))
        assertEquals(JourneyGenerator.ALGORITHM_VERSION, journey.generationAlgorithmVersion)
        assertEquals(1, journey.reviewAlgorithmVersion)
        assertTrue(family.getProgress(child.id).isEmpty())
        assertEquals(0, database.dao().countAttempts(child.id))
    }

    @Test fun absentPlanKeepsTheExistingProposalAndQuantityBehavior() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        val legacy = JourneyRepository(database, Clock.fixed(at, utc), utc)
        val proposal = listOf(AyahKey(114, 2), AyahKey(114, 3), AyahKey(114, 4))
        assertEquals(proposal.take(2), newTargets(legacy.today(child.id, JourneyType.MORNING, proposal)))
        assertNull(database.childProfilePlanDao().getPlan(child.id))
        assertNull(database.childProfilePlanDao().getSettings(child.id))
    }

    @Test fun plannedNewTargetsReadTheCurrentProgressRatherThanTheCallersOldProposal() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 3)
        savePlan(child.id, start = 1, end = 6)
        family.recordRecall(evidence(child.id, "verified", 1, true, true, true, at.minusSeconds(60)))
        family.recordRecall(evidence(child.id, "unconfirmed", 2, true, true, false, at.minusSeconds(60)))
        family.recordRecall(evidence(child.id, "care", 3, false, false, false, at.minusSeconds(60)))
        val progressBefore = family.getProgress(child.id)
        val journey = journeys().today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        assertEquals(listOf(AyahKey(1, 2), AyahKey(1, 4), AyahKey(1, 5)), newTargets(journey))
        assertTrue(journey.items.single { it.kind == JourneyStepKind.OLD_REVIEW }.targetAyahs.contains(AyahKey(1, 3)))
        assertEquals(progressBefore, family.getProgress(child.id))
        assertEquals(3, database.dao().countAttempts(child.id))
    }

    @Test fun reviewOnlyDayRetainsDueReviewsWithoutNewLearningOrScheduleMutation() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        savePlan(child.id, memorizationMask = 1, reviewMask = 64)
        family.recordRecall(evidence(child.id, "care", 4, false, false, false, at.minusSeconds(60)))
        val progressBefore = family.getProgress(child.id)
        val journey = journeys().today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        assertTrue(newTargets(journey).isEmpty())
        assertEquals(listOf(AyahKey(1, 4)), journey.items.single { it.kind == JourneyStepKind.REVIEW_CARE }.targetAyahs)
        assertEquals(progressBefore, family.getProgress(child.id))
    }

    @Test fun daySelectionUsesTheJourneyLocalZoneAtTheMondayBoundary() = runBlocking {
        val a = family.createChild("A", AgeBand.AGES_7_TO_9, 1)
        val b = family.createChild("B", AgeBand.AGES_7_TO_9, 1)
        savePlan(a.id, memorizationMask = 1)
        savePlan(b.id, memorizationMask = 1)
        val nearMidnight = Instant.parse("2026-10-11T23:30:00Z")
        val cairo = journeys(nearMidnight, ZoneId.of("Africa/Cairo"))
            .today(a.id, JourneyType.MORNING)
        val sunday = journeys(nearMidnight, utc).today(b.id, JourneyType.MORNING)
        assertEquals("2026-10-12", cairo.key.localDate.toString())
        assertEquals(listOf(AyahKey(1, 1)), newTargets(cairo))
        assertEquals("2026-10-11", sunday.key.localDate.toString())
        assertTrue(newTargets(sunday).isEmpty())
    }

    @Test fun editingPlanAndQuantityKeepsTheStartedJourneySessionAndEvidenceIntact() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        savePlan(child.id, start = 2, end = 6)
        val repo = journeys()
        val saved = repo.today(child.id, JourneyType.MORNING)
        val listen = saved.items.single { it.kind == JourneyStepKind.LISTEN }
        val started = repo.acknowledge(saved.key, listen.index)
        val session = SessionRecord(child.id, 1, 2, 2, "SEE", startedAtMillis = at.toEpochMilli())
        family.saveSession(child.id, session)
        family.recordRecall(evidence(child.id, "existing-recall", 2, true, true, true, at))
        val progressBefore = family.getProgress(child.id)
        savePlan(child.id, surah = 114, start = 3, end = 6, quantity = 1)
        assertEquals(started, repo.today(child.id, JourneyType.MORNING, listOf(AyahKey(2, 1))))
        assertEquals(started, repo.get(saved.key))
        assertEquals(session, family.getSession(child.id))
        assertEquals(progressBefore, family.getProgress(child.id))
        assertEquals(1, database.dao().countAttempts(child.id))
        val tomorrow = journeys(at.plusSeconds(86400)).today(child.id, JourneyType.MORNING)
        assertEquals(listOf(AyahKey(114, 3)), newTargets(tomorrow))
        assertEquals(2, database.journeyDao().listJourneys(child.id).size)
    }

    @Test fun plansAndDaysRemainIndependentForTwoChildren() = runBlocking {
        val a = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        val b = family.createChild("B", AgeBand.AGES_7_TO_9, 1)
        savePlan(a.id, start = 2, end = 6)
        savePlan(b.id, surah = 114, start = 4, end = 6)
        val repo = journeys()
        val aJourney = repo.today(a.id, JourneyType.MORNING)
        val bJourney = repo.today(b.id, JourneyType.MORNING)
        assertEquals(listOf(AyahKey(1, 2), AyahKey(1, 3)), newTargets(aJourney))
        assertEquals(listOf(AyahKey(114, 4)), newTargets(bJourney))
        savePlan(a.id, memorizationMask = 0)
        assertEquals(bJourney, repo.today(b.id, JourneyType.MORNING))
        assertTrue(newTargets(journeys(at.plusSeconds(86400)).today(a.id, JourneyType.MORNING)).isEmpty())
        assertEquals(listOf(AyahKey(114, 4)),
            newTargets(journeys(at.plusSeconds(86400)).today(b.id, JourneyType.MORNING)))
    }

    @Test fun anExplicitPlanStillYieldsToTheUnchangedCareBacklogRule() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        savePlan(child.id)
        (1..11).forEach { ayah ->
            val key = ProgressKey(ChildId.parse(child.id), AyahKey(2, ayah))
            family.recordRecall(RecallEvidence("care-$ayah", key, false, false, false, at.minusSeconds(60)))
        }
        val journey = journeys().today(child.id, JourneyType.MORNING)
        assertTrue(journey.reviewOnly)
        assertTrue(newTargets(journey).isEmpty())
        assertEquals(listOf(AyahKey(2, 1), AyahKey(2, 2)),
            journey.items.single { it.kind == JourneyStepKind.REVIEW_CARE }.targetAyahs)
        assertEquals(JourneyGenerator.ALGORITHM_VERSION, journey.generationAlgorithmVersion)
        assertEquals(1, journey.reviewAlgorithmVersion)
    }

    @Test fun missingCatalogOrCorruptCanonicalBoundsCannotPersistAnUnsavedJourney() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        savePlan(child.id)
        reject { JourneyRepository(database, Clock.fixed(at, utc), utc).today(child.id, JourneyType.MORNING) }
        assertTrue(database.journeyDao().listJourneys(child.id).isEmpty())
        val stored = checkNotNull(database.childProfilePlanDao().getPlan(child.id))
        stored.endAyah = Int.MAX_VALUE
        database.childProfilePlanDao().upsertPlan(stored)
        reject { journeys().today(child.id, JourneyType.MORNING) }
        assertTrue(database.journeyDao().listJourneys(child.id).isEmpty())
        assertTrue(family.getProgress(child.id).isEmpty())
    }

    @Test fun savedJourneyRemainsReadableWithoutRequiringTheNewProposalCatalog() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        savePlan(child.id)
        val saved = journeys().today(child.id, JourneyType.MORNING)
        val withoutCatalog = JourneyRepository(database, Clock.fixed(at, utc), utc)
        assertEquals(saved, withoutCatalog.today(child.id, JourneyType.MORNING))
        assertEquals(saved, withoutCatalog.previewToday(child.id, JourneyType.MORNING))
    }

    private fun journeys(time: Instant = at, zone: ZoneId = utc) =
        JourneyRepository(database, Clock.fixed(time, utc), zone, catalogProvider = { catalog })

    private fun newTargets(journey: DailyJourney): List<AyahKey> =
        journey.items.firstOrNull { it.kind == JourneyStepKind.NEW_MEMORIZATION }?.targetAyahs.orEmpty()

    private suspend fun savePlan(childId: String, surah: Int = 1, start: Int = 1, end: Int = 6,
        memorizationMask: Int = 127, reviewMask: Int = 127, quantity: Int? = null) {
        val configuration = checkNotNull(family.getChildConfiguration(childId))
        val child = configuration.child
        val plan = MemorizationPlan(ChildId.parse(childId), surah, start, end,
            memorizationMask, reviewMask, 3, at)
        family.saveChildProfileAndPlan(childId, child.name, child.ageBand, quantity ?: child.dailyAyahs,
            configuration.settings, plan, catalog) {}
    }

    private fun evidence(childId: String, eventId: String, ayah: Int,
        withoutText: Boolean, connected: Boolean, parentConfirmed: Boolean, time: Instant) =
        RecallEvidence(eventId, ProgressKey(ChildId.parse(childId), AyahKey(1, ayah)),
            withoutText, connected, parentConfirmed, time)

    private suspend fun reject(block: suspend () -> Any?) {
        try { block(); fail("Expected rejected stored-plan generation") }
        catch (failure: IllegalArgumentException) { assertNotNull(failure.message) }
        catch (failure: IllegalStateException) { assertNotNull(failure.message) }
    }
}
