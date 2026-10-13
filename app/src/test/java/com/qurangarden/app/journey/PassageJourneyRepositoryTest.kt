package com.qurangarden.app.journey

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.PassageRecallRepository
import com.qurangarden.app.data.toEntity
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.journey.JourneyItemStatus
import com.qurangarden.core.journey.JourneyKey
import com.qurangarden.core.journey.JourneyStepKind
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.quran.QuranCatalog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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
class PassageJourneyRepositoryTest {
    private lateinit var database: QuranGardenDatabase
    private lateinit var catalog: QuranCatalog
    private lateinit var family: QuranGardenRepository
    private lateinit var passages: PassageRecallRepository
    private val at = Instant.parse("2026-10-12T09:00:00Z")
    private val utc = ZoneId.of("UTC")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        family = QuranGardenRepository(database); passages = PassageRecallRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }

    @After fun cleanup() { database.close() }

    @Test fun completeSetOfLegacyAyahBooleansCannotCompleteConnectedRangeOrLinking() = runBlocking {
        val child = child()
        (1..3).forEach { ayah -> family.recordRecall(RecallEvidence("old-$ayah",
            ProgressKey(ChildId.parse(child), AyahKey(1, ayah)), true, true, true, at)) }
        val link = save(child, JourneyStepKind.LINK, listOf(AyahKey(1, 2)), JourneyType.MORNING)
        val continuous = save(child, JourneyStepKind.CONNECTED_RECITATION,
            listOf(AyahKey(1, 1), AyahKey(1, 2), AyahKey(1, 3)), JourneyType.EVENING)
        reject { repo().completeFromStoredRecall(link, 0) }
        reject { repo().completeFromStoredRecall(continuous, 0) }
        assertEquals(1, repo().missingPassageTargets(link, 0).size)
        assertEquals(1, repo().missingPassageTargets(continuous, 0).size)
        assertEquals(JourneyItemStatus.PENDING, repo().get(link)!!.currentItem!!.status)
        assertEquals(3, database.dao().countAttempts(child))
    }

    @Test fun directionIsPartOfLinkEvidenceAndEveryTargetNeedsItsOwnCorrectLink() = runBlocking {
        val child = child()
        val key = save(child, JourneyStepKind.LINK, listOf(AyahKey(1, 2), AyahKey(1, 3)))
        val targets = repo().missingPassageTargets(key, 0)
        assertEquals(listOf(PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 1, 2, 2),
            PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 2, 3, 3)), targets)
        passages.record(proof(child, "range-same", PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 3, 3)), catalog)
        reject { repo().completeFromStoredRecall(key, 0) }
        passages.record(proof(child, "first-link", targets[0]), catalog)
        reject { repo().completeFromStoredRecall(key, 0) }
        assertEquals(listOf(targets[1]), repo().missingPassageTargets(key, 0))
        passages.record(proof(child, "second-link", targets[1]), catalog)
        val complete = repo().completeFromStoredRecall(key, 0)
        assertEquals(setOf("first-link", "second-link"), complete.items.single().evidenceEventIds)
        assertNotNull(complete.completedAt)
        assertTrue(family.getProgress(child).isEmpty())
        assertEquals(0, database.dao().countAttempts(child))
    }

    @Test fun firstAyahLinksForwardAndLastSingleAyahContinuousRecallExpandsBackwardWithinSurah() = runBlocking {
        val child = child()
        val first = save(child, JourneyStepKind.LINK, listOf(AyahKey(1, 1)))
        assertEquals(listOf(PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1, 1, 2, 1)),
            repo().missingPassageTargets(first, 0))
        val last = save(child, JourneyStepKind.CONNECTED_RECITATION, listOf(AyahKey(114, 6)), JourneyType.EVENING)
        assertEquals(listOf(PassageRecallTarget(PassageRecallKind.CONTINUOUS, 114, 5, 6, 6)),
            repo().missingPassageTargets(last, 0))
    }

    @Test fun uninterruptedWiderRangeCoversTargetsButCannotSkipMissingSameSurahOrOtherSurahGroups() = runBlocking {
        val child = child()
        val key = save(child, JourneyStepKind.CONNECTED_RECITATION,
            listOf(AyahKey(1, 2), AyahKey(1, 3), AyahKey(114, 5), AyahKey(114, 6)))
        passages.record(proof(child, "wider", PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 7, 7)), catalog)
        reject { repo().completeFromStoredRecall(key, 0) }
        assertEquals(listOf(PassageRecallTarget(PassageRecallKind.CONTINUOUS, 114, 5, 6, 6)),
            repo().missingPassageTargets(key, 0))
        passages.record(proof(child, "second-surah", PassageRecallTarget(PassageRecallKind.CONTINUOUS, 114, 5, 6, 6)), catalog)
        assertEquals(setOf("wider", "second-surah"), repo().completeFromStoredRecall(key, 0).items.single().evidenceEventIds)
    }

    @Test fun otherChildOldFutureHelpedInterruptedShownAndFailedEvidenceCannotComplete() = runBlocking {
        val child = child(); val other = child("Other")
        val key = save(child, JourneyStepKind.CONNECTED_RECITATION, listOf(AyahKey(1, 1), AyahKey(1, 2)))
        val target = repo().missingPassageTargets(key, 0).single()
        val attempts = listOf(proof(other, "other", target), proof(child, "old", target).copy(occurredAt = at.minusMillis(1)),
            proof(child, "future", target).copy(occurredAt = at.plusMillis(1)),
            proof(child, "helped", target).copy(assisted = true), proof(child, "interrupted", target).copy(continuous = false),
            proof(child, "shown", target).copy(hiddenText = false), proof(child, "failed", target).copy(succeeded = false))
        attempts.forEach { passages.record(it, catalog); reject { repo().completeFromStoredRecall(key, 0) } }
        assertEquals(listOf(target), repo().missingPassageTargets(key, 0))
        passages.record(proof(child, "fresh", target), catalog)
        assertEquals(setOf("fresh"), repo().completeFromStoredRecall(key, 0).items.single().evidenceEventIds)
    }

    @Test fun orderedCompletionAndReplayNeverAddIndividualProgressOrDuplicateProofs() = runBlocking {
        val child = child()
        val key = save(child, JourneyStepKind.CONNECTED_RECITATION, listOf(AyahKey(1, 1)))
        val target = repo().missingPassageTargets(key, 0).single()
        passages.record(proof(child, "verified", target), catalog)
        val done = repo().completeFromStoredRecall(key, 0)
        assertEquals(done, repo().completeFromStoredRecall(key, 0))
        assertTrue(repo().missingPassageTargets(key, 0).isEmpty())
        assertEquals(1, passages.list(child).size)
        assertEquals(0, database.dao().countAttempts(child))
        assertTrue(family.getProgress(child).isEmpty())
        assertTrue(family.unlocks(child).isEmpty())
    }

    @Test fun missingCanonicalSourceAndNonPassageTargetRequestsFailWithoutCompletingJourney() = runBlocking {
        val child = child()
        val key = save(child, JourneyStepKind.LINK, listOf(AyahKey(1, 2)))
        reject { JourneyRepository(database, Clock.fixed(at, utc), utc).completeFromStoredRecall(key, 0) }
        reject { JourneyRepository(database, Clock.fixed(at, utc), utc).missingPassageTargets(key, 0) }
        val listen = save(child, JourneyStepKind.LISTEN, listOf(AyahKey(1, 1)), JourneyType.EVENING)
        reject { repo().missingPassageTargets(listen, 0) }
        assertEquals(JourneyStepKind.LINK, repo().get(key)!!.currentItem!!.kind)
    }

    @Test fun aCorruptPersistedRangeBeyondCanonicalSurahBoundaryCannotApproveCoveredTargets() = runBlocking {
        val child = child()
        val key = save(child, JourneyStepKind.CONNECTED_RECITATION, listOf(AyahKey(114, 1), AyahKey(114, 2)))
        database.passageRecallDao().insert(proof(child, "corrupt-too-long",
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 114, 1, 7, 7)).toEntity())
        reject { repo().completeFromStoredRecall(key, 0) }
        reject { repo().missingPassageTargets(key, 0) }
        assertEquals(JourneyItemStatus.PENDING, repo().get(key)!!.currentItem!!.status)
        assertTrue(family.getProgress(child).isEmpty())
    }

    private fun repo() = JourneyRepository(database, Clock.fixed(at, utc), utc, catalogProvider = { catalog })

    private suspend fun child(name: String = "Seed"): String {
        val child = family.createChild(name, AgeBand.AGES_7_TO_9)
        database.dao().getChild(child.id)!!.also {
            it.createdAtMillis = at.minusSeconds(100).toEpochMilli(); it.updatedAtMillis = it.createdAtMillis
            database.dao().upsertChild(it)
        }
        return child.id
    }

    private fun save(child: String, kind: JourneyStepKind, ayahs: List<AyahKey>,
        type: JourneyType = JourneyType.MORNING): JourneyKey {
        val key = JourneyKey(ChildId.parse(child), LocalDate.parse("2026-10-12"), type)
        database.journeyDao().insertJourney(JourneyEntity().also {
            it.childId = child; it.localDate = key.localDate.toString(); it.journeyType = type.name
            it.zoneId = utc.id; it.generatedAtMillis = at.toEpochMilli()
            it.generationAlgorithmVersion = 1; it.reviewAlgorithmVersion = 1
        })
        database.journeyDao().insertItems(listOf(JourneyItemEntity().also {
            it.childId = child; it.localDate = key.localDate.toString(); it.journeyType = type.name
            it.stepIndex = 0; it.kind = kind.name; it.status = JourneyItemStatus.PENDING.name
            it.targetAyahs = JSONArray().apply { ayahs.forEach { key -> put(JSONArray().put(key.surah).put(key.ayah)) } }.toString()
        }))
        return key
    }

    private fun proof(child: String, id: String, target: PassageRecallTarget) = PassageRecallEvidence(
        id, ChildId.parse(child), target, true, true, false, true, true, at)

    private suspend fun reject(block: suspend () -> Any?) {
        try { block(); fail("Expected refused passage journey completion") }
        catch (failure: IllegalArgumentException) { assertNotNull(failure.message) }
        catch (failure: IllegalStateException) { assertNotNull(failure.message) }
    }
}
