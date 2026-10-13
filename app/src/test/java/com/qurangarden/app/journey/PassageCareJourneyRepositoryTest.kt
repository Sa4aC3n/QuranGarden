package com.qurangarden.app.journey

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.PassageRecallRepository
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.data.toEntity
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.journey.JourneyItemStatus
import com.qurangarden.core.journey.JourneyStepKind
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
class PassageCareJourneyRepositoryTest {
    private lateinit var database: QuranGardenDatabase
    private lateinit var catalog: QuranCatalog
    private lateinit var family: QuranGardenRepository
    private lateinit var passages: PassageRecallRepository
    private val at = Instant.parse("2026-10-13T09:00:00Z")
    private val utc = ZoneId.of("UTC")
    private val target = PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1, 2, 3, 2)

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        family = QuranGardenRepository(database)
        passages = PassageRecallRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }

    @After fun cleanup() { database.close() }

    @Test fun observedDirectionalFailureBecomesTheFirstWholeScopedActivityAndReducesNewQuantity() = runBlocking {
        val child = child(quantity = 3)
        passages.record(evidence(child, "failed", success = false, time = at.minusSeconds(10)), catalog)
        val plan = repo().today(child, JourneyType.MORNING, listOf(AyahKey(1, 5), AyahKey(1, 6)))
        val item = plan.currentItem!!
        assertEquals(JourneyStepKind.LINK, item.kind)
        assertEquals(listOf(target), item.passageRecallTargets)
        assertEquals(target.ayahs, item.targetAyahs)
        assertEquals(listOf(AyahKey(1, 5)), plan.items.single { it.kind == JourneyStepKind.NEW_MEMORIZATION }.targetAyahs)
        assertEquals(listOf(target), repo().missingPassageTargets(plan.key, item.index))
        assertTrue(family.getProgress(child).isEmpty())
        assertEquals(0, database.dao().countAttempts(child))
    }

    @Test fun exactCurrentToNextAndRangeStartDirectionsSurviveRoomAndNeedFreshMatchingProof() = runBlocking {
        listOf(target, PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 1, 3, 3)).forEachIndexed { index, directed ->
            val child = child(name = "Direction $index")
            passages.record(evidence(child, "fail-$index", directed, false, at.minusSeconds(10)), catalog)
            val plan = repo().today(child, JourneyType.MORNING, listOf(AyahKey(1, 5)))
            val item = plan.currentItem!!
            assertEquals(plan, repo().get(plan.key))
            assertEquals(listOf(directed), repo().missingPassageTargets(plan.key, item.index))
            passages.record(evidence(child, "wrong-$index", PassageRecallTarget(
                PassageRecallKind.PREVIOUS_TO_CURRENT, directed.surah, directed.endAyah - 1,
                directed.endAyah, directed.endAyah)), catalog)
            reject { repo().completeFromStoredRecall(plan.key, item.index) }
            passages.record(evidence(child, "matching-$index", directed), catalog)
            val done = repo().completeFromStoredRecall(plan.key, item.index)
            assertEquals(setOf("matching-$index"), done.items[item.index].evidenceEventIds)
            assertEquals(JourneyItemStatus.COMPLETED, done.items[item.index].status)
            assertEquals(done, repo().completeFromStoredRecall(plan.key, item.index))
            assertTrue(family.getProgress(child).isEmpty())
            assertTrue(family.unlocks(child).isEmpty())
        }
    }

    @Test fun aWholeContinuousCareRangeIsNotFragmentedOrConvertedIntoPerAyahMastery() = runBlocking {
        val child = child()
        val whole = PassageRecallTarget(PassageRecallKind.CONTINUOUS, 2, 1, 30, 30)
        passages.record(evidence(child, "whole-fail", whole, false, at.minusSeconds(10)), catalog)
        val plan = repo().today(child, JourneyType.EVENING)
        val item = plan.currentItem!!
        assertTrue(plan.reviewOnly)
        assertEquals(whole.ayahs, item.targetAyahs)
        assertEquals(listOf(whole), item.passageRecallTargets)
        assertEquals(1, plan.items.count { it.targetAyahs.isNotEmpty() })
        passages.record(evidence(child, "partial", whole.copy(endAyah = 29, anchorAyah = 29)), catalog)
        reject { repo().completeFromStoredRecall(plan.key, item.index) }
        passages.record(evidence(child, "whole-ok", whole), catalog)
        val done = repo().completeFromStoredRecall(plan.key, item.index)
        assertEquals(at, done.completedAt)
        assertTrue(family.getProgress(child).isEmpty())
        assertEquals(0, database.dao().countAttempts(child))
    }

    @Test fun historicalGenerationOnePlanIsNeverRegeneratedAfterNewCareAppears() = runBlocking {
        val child = child()
        val plan = repo().today(child, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE daily_journeys SET generationAlgorithmVersion = 1 WHERE childId = ?", arrayOf(child))
        val historical = repo().get(plan.key)!!
        passages.record(evidence(child, "later-failure", success = false, time = at), catalog)
        assertEquals(historical, repo().today(child, JourneyType.MORNING, listOf(AyahKey(1, 5))))
        assertEquals(historical, repo().previewToday(child, JourneyType.MORNING))
        assertEquals(1, historical.generationAlgorithmVersion)
        assertTrue(historical.items.all { it.passageRecallTargets.isEmpty() })
        val tomorrow = repo(at.plusSeconds(86_400)).today(child, JourneyType.MORNING, listOf(AyahKey(1, 5)))
        assertEquals(2, tomorrow.generationAlgorithmVersion)
        assertEquals(listOf(target), tomorrow.currentItem!!.passageRecallTargets)
    }

    @Test fun changedCareHistoryCannotChangeASavedExactTargetOrDuplicateItsDailyRows() = runBlocking {
        val child = child()
        passages.record(evidence(child, "initial-care", success = false, time = at.minusSeconds(10)), catalog)
        val plans = listOf(async { repo().today(child, JourneyType.MORNING) },
            async { repo().today(child, JourneyType.MORNING) }).awaitAll()
        assertEquals(plans[0], plans[1])
        passages.record(evidence(child, "later-care", target.copy(startAyah = 4, endAyah = 5, anchorAyah = 4),
            false, at), catalog)
        assertEquals(plans[0], repo().today(child, JourneyType.MORNING))
        assertEquals(1, database.journeyDao().listJourneys(child).size)
        assertEquals(10, database.journeyDao().listItems(child, plans[0].key.localDate.toString(), JourneyType.MORNING.name).size)
    }

    @Test fun childIsolationAndFutureUnconfirmedOrResolvedAttemptsDoNotCreateCareActivities() = runBlocking {
        val a = child("A")
        val b = child("B")
        passages.record(evidence(a, "a-failed", success = false, time = at.minusSeconds(20)), catalog)
        passages.record(evidence(a, "a-resolved", time = at.minusSeconds(10)), catalog)
        passages.record(evidence(a, "a-future", success = false, time = at.plusMillis(1)), catalog)
        database.passageRecallDao().insert(evidence(a, "a-unconfirmed", success = false).copy(parentConfirmed = false).toEntity())
        val aPlan = repo().today(a, JourneyType.MORNING, listOf(AyahKey(1, 5)))
        val bPlan = repo().today(b, JourneyType.MORNING, listOf(AyahKey(1, 5)))
        assertTrue(aPlan.items.all { it.passageRecallTargets.isEmpty() })
        assertTrue(bPlan.items.all { it.passageRecallTargets.isEmpty() })
        assertEquals(JourneyStepKind.LISTEN, aPlan.currentItem!!.kind)
        assertEquals(JourneyStepKind.LISTEN, bPlan.currentItem!!.kind)
    }

    @Test fun unavailableCatalogAndCorruptSourceRangesCannotPersistANewCarePlan() = runBlocking {
        val child = child()
        passages.record(evidence(child, "failure", success = false, time = at.minusSeconds(10)), catalog)
        reject { JourneyRepository(database, Clock.fixed(at, utc), utc).today(child, JourneyType.MORNING) }
        assertTrue(database.journeyDao().listJourneys(child).isEmpty())
        database.passageRecallDao().insert(evidence(child, "corrupt", PassageRecallTarget(
            PassageRecallKind.CONTINUOUS, 114, 1, 7, 7), false).toEntity())
        reject { repo().today(child, JourneyType.MORNING) }
        assertTrue(database.journeyDao().listJourneys(child).isEmpty())
        assertTrue(family.getProgress(child).isEmpty())
    }

    @Test fun metadataParserPreservesDirectionsAndRejectsCoercionsOversizedOrMalformedReferences() {
        assertEquals(listOf(target), readJourneyPassageTargets(writeJourneyPassageTargets(listOf(target))))
        listOf("[[\"CURRENT_TO_NEXT\",1,2,3,2,999]]", "[[\"CURRENT_TO_NEXT\",\"1\",2,3,2]]",
            "[[\"CURRENT_TO_NEXT\",1.0,2,3,2]]", "[[\"CURRENT_TO_NEXT\",1,2,3,3]]",
            "[[\"CURRENT_TO_NEXT\",1,2,3,2],[\"CURRENT_TO_NEXT\",1,2,3,2]]", " ".repeat(4_097)).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { readJourneyPassageTargets(invalid) }
        }
    }

    private fun repo(time: Instant = at) = JourneyRepository(database, Clock.fixed(time, utc), utc, catalogProvider = { catalog })
    private suspend fun child(name: String = "Seed", quantity: Int = 1): String {
        val child = family.createChild(name, AgeBand.AGES_7_TO_9, quantity)
        database.dao().getChild(child.id)!!.also {
            it.createdAtMillis = at.minusSeconds(100).toEpochMilli()
            it.updatedAtMillis = it.createdAtMillis
            database.dao().upsertChild(it)
        }
        return child.id
    }
    private fun evidence(child: String, id: String, directed: PassageRecallTarget = target,
        success: Boolean = true, time: Instant = at) = PassageRecallEvidence(id, ChildId.parse(child),
        directed, true, true, false, success, true, time)
    private suspend fun reject(block: suspend () -> Any?) {
        try { block(); fail("Expected rejected care journey mutation") }
        catch (failure: IllegalArgumentException) { assertNotNull(failure.message) }
        catch (failure: IllegalStateException) { assertNotNull(failure.message) }
    }
}
