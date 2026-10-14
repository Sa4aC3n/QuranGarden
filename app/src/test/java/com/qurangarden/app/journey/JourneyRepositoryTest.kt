package com.qurangarden.app.journey

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.data.PassageRecallRepository
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.CompanionSession
import com.qurangarden.core.journey.CompanionState
import com.qurangarden.core.journey.HabitAnchor
import com.qurangarden.core.journey.HabitAnchorType
import com.qurangarden.core.journey.JourneyContentAvailability
import com.qurangarden.core.journey.JourneyGenerator
import com.qurangarden.core.journey.JourneyItemStatus
import com.qurangarden.core.journey.JourneyStepKind
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.journey.JourneyUnavailableReason
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import com.qurangarden.core.quran.QuranCatalog
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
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
class JourneyRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var family: QuranGardenRepository
    private lateinit var journeys: JourneyRepository
    private lateinit var catalog: QuranCatalog
    private val at = Instant.parse("2026-10-07T09:00:00Z")
    private val zone = ZoneId.of("Africa/Cairo")

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .allowMainThreadQueries().build()
        family = QuranGardenRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        journeys = repository(database)
    }

    @After fun teardown() { database.close() }

    @Test fun admittedCardReadingCompletesOnlyItsBoundJourneyAndCreatesNoRecallProgress() = runBlocking {
        val child = family.createChild("Card fixture", AgeBand.AGES_7_TO_9)
        val plan = journeys.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)),
            JourneyContentAvailability(whyCardId = "secular-fixture-card"))
        val completed = journeys.completeReviewedCard(plan.key, 0, "secular-fixture-card", JourneyStepKind.WHY_CARD) {}
        assertEquals(JourneyItemStatus.COMPLETED, completed.items.first().status)
        assertTrue(completed.items.first().evidenceEventIds.isEmpty())
        assertTrue(database.dao().listProgress(child.id).isEmpty())
        assertEquals(1, completed.completedCount)
        assertNull(completed.completedAt)
    }

    @Test fun wrongCardIdentityOrActivityCannotCompleteAStoredPurposeCard() = runBlocking {
        val child = family.createChild("Card fixture", AgeBand.AGES_7_TO_9)
        val plan = journeys.today(child.id, JourneyType.MORNING, content =
            JourneyContentAvailability(whyCardId = "secular-fixture-card"))
        reject { journeys.completeReviewedCard(plan.key, 0, "other-fixture", JourneyStepKind.WHY_CARD) {} }
        reject { journeys.completeReviewedCard(plan.key, 0, "secular-fixture-card", JourneyStepKind.CLOSING_CARD) {} }
        assertEquals(plan, journeys.get(plan.key))
    }

    @Test fun revokedCardScopeBeforeOrAfterWritesRollsBackTheWholeAcknowledgement() = runBlocking {
        val child = family.createChild("Card fixture", AgeBand.AGES_7_TO_9)
        val plan = journeys.today(child.id, JourneyType.MORNING, content =
            JourneyContentAvailability(whyCardId = "secular-fixture-card"))
        reject { journeys.completeReviewedCard(plan.key, 0, "secular-fixture-card", JourneyStepKind.WHY_CARD) {
            error("Synthetic scope revoked before entry")
        } }
        assertEquals(plan, journeys.get(plan.key))
        var checks = 0
        reject { journeys.completeReviewedCard(plan.key, 0, "secular-fixture-card", JourneyStepKind.WHY_CARD) {
            check(++checks == 1) { "Synthetic scope revoked before commit" }
        } }
        assertEquals(2, checks)
        assertEquals(plan, journeys.get(plan.key))
    }

    @Test fun replayingTheSameValidCardReadIsIdempotent() = runBlocking {
        val child = family.createChild("Card fixture", AgeBand.AGES_7_TO_9)
        val plan = journeys.today(child.id, JourneyType.MORNING, content =
            JourneyContentAvailability(whyCardId = "secular-fixture-card"))
        val first = journeys.completeReviewedCard(plan.key, 0, "secular-fixture-card", JourneyStepKind.WHY_CARD) {}
        assertEquals(first, journeys.completeReviewedCard(plan.key, 0, "secular-fixture-card", JourneyStepKind.WHY_CARD) {})
    }

    @Test fun concurrentGenerationCommitsExactlyOneImmutableDailyPlan() = runBlocking {
        val child = family.createChild("Seed", AgeBand.AGES_7_TO_9, 2)
        val originalContent = JourneyContentAvailability(whyCardId = "original-source")
        val first = listOf(async { journeys.today(child.id, JourneyType.MORNING,
            listOf(AyahKey(1, 1)), originalContent) },
            async { journeys.today(child.id, JourneyType.MORNING,
                listOf(AyahKey(1, 2)), originalContent) }).awaitAll()
        assertEquals(first[0], first[1])
        val existing = journeys.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 3)),
            JourneyContentAvailability(whyCardId = "new-content-must-not-regenerate"))
        assertEquals(first[0], existing)
        assertEquals(1, database.journeyDao().listJourneys(child.id).size)
        assertEquals(9, database.journeyDao().listItems(child.id,
            existing.key.localDate.toString(), JourneyType.MORNING.name).size)
    }

    @Test fun aNewSourceActivatesTodaysUntouchedOpeningCardWithoutCreatingLearningCredit() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        val original = journeys.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        assertEquals(JourneyStepKind.LISTEN, original.currentItem?.kind)
        val content = JourneyContentAvailability(whyCardId = "new-source-opening")
        val preview = journeys.previewToday(child.id, JourneyType.MORNING,
            listOf(AyahKey(1, 2)), content)
        assertEquals(JourneyStepKind.WHY_CARD, preview.currentItem?.kind)
        assertEquals("new-source-opening", preview.currentItem?.contentId)
        assertEquals(original, journeys.get(original.key))

        val activated = journeys.today(child.id, JourneyType.MORNING,
            listOf(AyahKey(1, 3)), content)
        assertEquals(preview, activated)
        assertEquals(activated, journeys.get(original.key))
        assertEquals(original.items.drop(1), activated.items.drop(1))
        assertEquals(original.generatedAt, activated.generatedAt)
        assertEquals(activated, journeys.today(child.id, JourneyType.MORNING, content = content))
        assertTrue(family.getProgress(child.id).isEmpty())
        assertEquals(0, database.dao().countAttempts(child.id))
        assertTrue(database.passageRecallDao().list(child.id).isEmpty())
        assertTrue(database.parentRewardDao().grants(child.id).isEmpty())
    }

    @Test fun aNewOpeningCardNeverMovesAnAlreadyStartedJourneyBackwards() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        val original = journeys.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        val advanced = journeys.acknowledge(original.key, checkNotNull(original.currentItem).index)
        val content = JourneyContentAvailability(whyCardId = "new-source-opening")
        assertEquals(advanced, journeys.previewToday(child.id, JourneyType.MORNING, content = content))
        assertEquals(advanced, journeys.today(child.id, JourneyType.MORNING, content = content))
        assertEquals(advanced, journeys.get(original.key))
        assertEquals(JourneyItemStatus.UNAVAILABLE, advanced.items.first().status)
        assertEquals(1, advanced.completedCount)
        assertEquals(JourneyStepKind.NEW_MEMORIZATION, advanced.currentItem?.kind)
    }

    @Test fun aMissingClosingCardCanActivateAheadOfTheCurrentStepWithoutChangingEvidenceOrTargets() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        family.recordRecall(evidence(child.id, "evening-source-fixture", 1))
        val original = journeys.today(child.id, JourneyType.EVENING)
        val advanced = journeys.completeFromStoredRecall(original.key, checkNotNull(original.currentItem).index)
        val content = JourneyContentAvailability(closingCardId = "new-source-closing",
            verifiedMeaningAyahs = setOf(AyahKey(1, 1)))
        val preview = journeys.previewToday(child.id, JourneyType.EVENING, content = content)
        assertEquals(advanced, journeys.get(original.key))
        val activated = journeys.today(child.id, JourneyType.EVENING, content = content)
        assertEquals(preview, activated)
        assertEquals(advanced.copy(items = advanced.items.map { item ->
            if (item.kind == JourneyStepKind.CLOSING_CARD) item.copy(status = JourneyItemStatus.PENDING,
                unavailableReason = null, contentId = "new-source-closing") else item
        }), activated)
        assertEquals(advanced.currentItem, activated.currentItem)
        assertEquals(1, database.dao().countAttempts(child.id))
        assertEquals(JourneyUnavailableReason.SOURCE_UNAVAILABLE,
            activated.items.single { it.kind == JourneyStepKind.MEANING }.unavailableReason)
    }

    @Test fun completedJourneysAndAlreadyBoundCardsStayUnchangedWhenAnotherSourceIsAdmitted() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        val original = journeys.today(child.id, JourneyType.MORNING)
        val completed = journeys.acknowledge(original.key, checkNotNull(original.currentItem).index)
        assertNotNull(completed.completedAt)
        val content = JourneyContentAvailability(whyCardId = "new-source-opening")
        assertEquals(completed, journeys.previewToday(child.id, JourneyType.MORNING, content = content))
        assertEquals(completed, journeys.today(child.id, JourneyType.MORNING, content = content))

        val another = family.createChild("B", AgeBand.AGES_7_TO_9)
        val bound = journeys.today(another.id, JourneyType.MORNING,
            content = JourneyContentAvailability(whyCardId = "original-source"))
        assertEquals(bound, journeys.today(another.id, JourneyType.MORNING, content = content))
        val read = journeys.completeReviewedCard(bound.key, 0, "original-source", JourneyStepKind.WHY_CARD) {}
        assertEquals(read, journeys.today(another.id, JourneyType.MORNING, content = content))
    }

    @Test fun sourceAdmissionOnlyTouchesTheRequestedChildAndCurrentDay() = runBlocking {
        val a = family.createChild("A", AgeBand.AGES_7_TO_9)
        val b = family.createChild("B", AgeBand.AGES_7_TO_9)
        val yesterday = repository(database, at.minusSeconds(86400)).today(a.id, JourneyType.MORNING)
        val today = journeys.today(a.id, JourneyType.MORNING)
        val otherChild = journeys.today(b.id, JourneyType.MORNING)
        val activated = journeys.today(a.id, JourneyType.MORNING,
            content = JourneyContentAvailability(whyCardId = "new-source-opening"))
        assertEquals(today.key, activated.key)
        assertEquals(JourneyItemStatus.PENDING, activated.items.first().status)
        assertEquals(yesterday, journeys.get(yesterday.key))
        assertEquals(otherChild, journeys.get(otherChild.key))
        assertEquals(0, database.dao().countAttempts(a.id))
        assertEquals(0, database.dao().countAttempts(b.id))
    }

    @Test fun aClosingCardAloneDoesNotFreezeEmptyEveningLearningTargetsBeforeItsAcknowledgement() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        val originalContent = JourneyContentAvailability(closingCardId = "original-closing-source")
        val original = journeys.today(child.id, JourneyType.EVENING, content = originalContent)
        assertTrue(original.items.all { it.targetAyahs.isEmpty() })
        assertEquals(JourneyStepKind.CLOSING_CARD, original.currentItem?.kind)
        assertEquals(original, journeys.get(original.key))

        family.recordRecall(evidence(child.id, "later-morning-learning", 1))
        val later = repository(database, at.plusSeconds(60))
        val changedSource = JourneyContentAvailability(closingCardId = "different-closing-source",
            verifiedMeaningAyahs = setOf(AyahKey(1, 1)))
        val preview = later.previewToday(child.id, JourneyType.EVENING, content = changedSource)
        assertEquals(original, journeys.get(original.key))
        val filled = later.today(child.id, JourneyType.EVENING, content = changedSource)
        assertEquals(preview, filled)
        assertEquals(original.generatedAt, filled.generatedAt)
        assertEquals(JourneyStepKind.RECALL, filled.currentItem?.kind)
        assertEquals(listOf(AyahKey(1, 1)), filled.currentItem?.targetAyahs)
        assertEquals("original-closing-source", filled.items.single { it.kind == JourneyStepKind.CLOSING_CARD }.contentId)
        assertEquals(0, filled.completedCount)
        assertEquals(1, database.dao().countAttempts(child.id))
        assertEquals(1, database.journeyDao().listJourneys(child.id).size)
    }

    @Test fun acknowledgingATargetlessClosingCardFinishesTheJourneyWithoutReopeningAfterLearning() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        val content = JourneyContentAvailability(closingCardId = "original-closing-source")
        val original = journeys.today(child.id, JourneyType.EVENING, content = content)
        val closing = checkNotNull(original.currentItem)
        val completed = journeys.completeReviewedCard(original.key, closing.index,
            "original-closing-source", JourneyStepKind.CLOSING_CARD) {}
        assertNotNull(completed.completedAt)
        family.recordRecall(evidence(child.id, "later-morning-learning", 1))
        val later = repository(database, at.plusSeconds(60))
        assertEquals(completed, later.previewToday(child.id, JourneyType.EVENING, content = content))
        assertEquals(completed, later.today(child.id, JourneyType.EVENING, content = content))
        assertTrue(checkNotNull(later.get(original.key)).items.all { it.targetAyahs.isEmpty() })
    }

    @Test fun childDayAndJourneyTypeHaveIndependentPlans() = runBlocking {
        val a = family.createChild("A", AgeBand.AGES_7_TO_9)
        val b = family.createChild("B", AgeBand.AGES_7_TO_9)
        val aMorning = journeys.today(a.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        val aEvening = journeys.today(a.id, JourneyType.EVENING)
        val bMorning = journeys.today(b.id, JourneyType.MORNING, listOf(AyahKey(1, 2)))
        val tomorrow = repository(database, at.plusSeconds(86400)).today(a.id, JourneyType.MORNING,
            listOf(AyahKey(1, 3)))
        assertNotEquals(aMorning.key, aEvening.key)
        assertNotEquals(aMorning.key, bMorning.key)
        assertNotEquals(aMorning.key, tomorrow.key)
        assertEquals(2, journeys.list(a.id).size)
        assertNull(journeys.get(aEvening.key))
        assertEquals(listOf(bMorning), journeys.list(b.id))
        assertEquals(aMorning, journeys.get(aMorning.key))
    }

    @Test fun emptyEveningPreviewAndOpeningDoNotFreezeTargetsBeforeMorningLearning() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        val empty = journeys.previewToday(child.id, JourneyType.EVENING)
        assertTrue(empty.items.all { it.status == JourneyItemStatus.UNAVAILABLE })
        assertNull(empty.completedAt)
        assertNull(journeys.get(empty.key))
        journeys.today(child.id, JourneyType.EVENING)
        assertNull(journeys.get(empty.key))

        family.recordRecall(evidence(child.id, "morning-first", 1))
        family.recordRecall(evidence(child.id, "morning-second", 2))
        val targets = listOf(AyahKey(1, 1), AyahKey(1, 2))
        val available = JourneyContentAvailability(verifiedMeaningAyahs = targets.toSet())
        val preview = journeys.previewToday(child.id, JourneyType.EVENING, content = available)
        assertEquals(targets, checkNotNull(preview.currentItem).targetAyahs)
        assertEquals(JourneyItemStatus.PENDING, preview.items.single { it.kind == JourneyStepKind.MEANING }.status)
        assertNull(journeys.get(preview.key))
        val started = journeys.today(child.id, JourneyType.EVENING, content = available)
        assertEquals(preview, started)
        assertEquals(started, journeys.get(started.key))
    }

    @Test fun legacyCompletelyUnavailableEmptyEveningCanAcquireTheLearnedTargets() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 1)
        val legacy = JourneyGenerator.generate(
            com.qurangarden.core.journey.JourneyKey(ChildId.parse(child.id), at.atZone(zone).toLocalDate(), JourneyType.EVENING),
            at, zone, emptyList(), emptyList(), 1)
        database.journeyDao().insertJourney(JourneyEntity().also {
            it.childId = child.id; it.localDate = legacy.key.localDate.toString(); it.journeyType = JourneyType.EVENING.name
            it.zoneId = zone.id; it.generatedAtMillis = at.toEpochMilli(); it.reviewOnly = false
            it.generationAlgorithmVersion = legacy.generationAlgorithmVersion
            it.reviewAlgorithmVersion = legacy.reviewAlgorithmVersion; it.completedAtMillis = at.toEpochMilli()
        })
        database.journeyDao().insertItems(legacy.items.map { item -> JourneyItemEntity().also {
            it.childId = child.id; it.localDate = legacy.key.localDate.toString(); it.journeyType = JourneyType.EVENING.name
            it.stepIndex = item.index; it.kind = item.kind.name; it.status = item.status.name
            it.unavailableReason = item.unavailableReason?.name
        } })
        assertEquals(legacy, journeys.get(legacy.key))
        family.recordRecall(evidence(child.id, "newly-learned", 1))
        val available = JourneyContentAvailability(verifiedMeaningAyahs = setOf(AyahKey(1, 1)))
        assertEquals(listOf(AyahKey(1, 1)), checkNotNull(journeys.previewToday(child.id,
            JourneyType.EVENING, content = available).currentItem).targetAyahs)
        val started = journeys.today(child.id, JourneyType.EVENING, content = available)
        assertEquals(JourneyStepKind.RECALL, started.currentItem?.kind)
        assertEquals(started, journeys.get(legacy.key))
        assertEquals(1, journeys.list(child.id).size)
        assertEquals(6, started.items.size)
    }

    @Test fun savedEveningTargetsStayImmutableAfterAnotherAyahIsLearned() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        family.recordRecall(evidence(child.id, "first-learned", 1))
        val original = journeys.today(child.id, JourneyType.EVENING,
            content = JourneyContentAvailability(verifiedMeaningAyahs = setOf(AyahKey(1, 1))))
        val started = journeys.completeFromStoredRecall(original.key, checkNotNull(original.currentItem).index)
        family.recordRecall(evidence(child.id, "later-learned", 2))
        val available = JourneyContentAvailability(verifiedMeaningAyahs = setOf(AyahKey(1, 1), AyahKey(1, 2)))
        assertEquals(started, journeys.previewToday(child.id, JourneyType.EVENING, content = available))
        assertEquals(started, journeys.today(child.id, JourneyType.EVENING, content = available))
        assertEquals(listOf(AyahKey(1, 1)), started.items.first().targetAyahs)
    }

    @Test fun meaningActivityRequiresExplicitConfirmationOfEveryPresentedTarget() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        family.recordRecall(evidence(child.id, "first-learned", 1))
        family.recordRecall(evidence(child.id, "second-learned", 2))
        val targets = listOf(AyahKey(1, 1), AyahKey(1, 2))
        var plan = journeys.today(child.id, JourneyType.EVENING,
            content = JourneyContentAvailability(verifiedMeaningAyahs = targets.toSet()))
        while (plan.currentItem?.kind != JourneyStepKind.MEANING) {
            plan = journeys.completeFromStoredRecall(plan.key, checkNotNull(plan.currentItem).index)
        }
        val item = checkNotNull(plan.currentItem)
        reject { journeys.acknowledge(plan.key, item.index) }
        reject { journeys.completeMeaningReview(plan.key, item.index, targets.take(1)) }
        reject { journeys.completeMeaningReview(plan.key, item.index, listOf(AyahKey(1, 3))) }
        assertEquals(plan, journeys.get(plan.key))
        val confirmed = journeys.completeMeaningReview(plan.key, item.index, targets)
        assertEquals(JourneyItemStatus.COMPLETED, confirmed.items[item.index].status)
        assertEquals(JourneyStepKind.CONNECTED_RECITATION, confirmed.currentItem?.kind)
        assertEquals(2, database.dao().countAttempts(child.id))
    }

    @Test fun audioAcknowledgementNeverWritesProgressAndCannotSkipAhead() = runBlocking {
        val child = family.createChild("Listener", AgeBand.AGES_4_TO_6)
        val plan = journeys.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        assertEquals(JourneyStepKind.LISTEN, plan.currentItem?.kind)
        reject { journeys.acknowledge(plan.key, 8) }
        reject { journeys.completeFromStoredRecall(plan.key, checkNotNull(plan.currentItem).index) }
        val listened = journeys.acknowledge(plan.key, checkNotNull(plan.currentItem).index)
        assertEquals(JourneyStepKind.NEW_MEMORIZATION, listened.currentItem?.kind)
        assertTrue(family.getProgress(child.id).isEmpty())
        assertEquals(0, database.dao().countAttempts(child.id))
        assertEquals(listened, journeys.acknowledge(plan.key, checkNotNull(plan.currentItem).index))
    }

    @Test fun recallingRequiresFreshVerifiedEvidenceForEveryTargetOfTheSameChild() = runBlocking {
        val a = family.createChild("A", AgeBand.AGES_7_TO_9, 2)
        val b = family.createChild("B", AgeBand.AGES_7_TO_9, 2)
        var plan = journeys.today(a.id, JourneyType.MORNING, listOf(AyahKey(1, 1), AyahKey(1, 2)))
        plan = journeys.acknowledge(plan.key, checkNotNull(plan.currentItem).index)
        val index = checkNotNull(plan.currentItem).index
        reject { journeys.acknowledge(plan.key, index) }
        reject { journeys.completeFromStoredRecall(plan.key, index) }
        family.recordRecall(evidence(b.id, "b-first", 1))
        reject { journeys.completeFromStoredRecall(plan.key, index) }
        family.recordRecall(evidence(a.id, "a-unconfirmed", 1).copy(parentConfirmed = false))
        reject { journeys.completeFromStoredRecall(plan.key, index) }
        family.recordRecall(evidence(a.id, "a-first", 1))
        reject { journeys.completeFromStoredRecall(plan.key, index) }
        family.recordRecall(evidence(a.id, "a-second", 2))
        val completed = journeys.completeFromStoredRecall(plan.key, index)
        assertEquals(JourneyItemStatus.COMPLETED, completed.items[index].status)
        assertEquals(setOf("a-first", "a-second"), completed.items[index].evidenceEventIds)
        assertEquals(1, family.getProgress(a.id, 1, 1)?.successfulRecallCount)
        assertEquals(1, family.getProgress(a.id, 1, 2)?.successfulRecallCount)
    }

    @Test fun orderedJourneyCompletionDoesNotDuplicateTheVerifiedRecallOrFarmMastery() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 1)
        database.dao().getChild(child.id)!!.also {
            it.createdAtMillis = at.minusSeconds(100).toEpochMilli(); it.updatedAtMillis = it.createdAtMillis
            database.dao().upsertChild(it)
        }
        var plan = journeys.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        plan = journeys.acknowledge(plan.key, checkNotNull(plan.currentItem).index)
        family.recordRecall(evidence(child.id, "verified-once", 1))
        while (plan.currentItem != null) {
            val item = checkNotNull(plan.currentItem)
            if (item.kind == JourneyStepKind.LINK || item.kind == JourneyStepKind.CONNECTED_RECITATION) {
                journeys.missingPassageTargets(plan.key, item.index).forEachIndexed { index, target ->
                    PassageRecallRepository(database).record(PassageRecallEvidence("passage-${item.index}-$index",
                        ChildId.parse(child.id), target, true, true, false, true, true, at), catalog)
                }
            }
            plan = if (item.kind.requiresVerifiedRecall) journeys.completeFromStoredRecall(plan.key, item.index)
                else journeys.acknowledge(plan.key, item.index)
        }
        assertEquals(at, plan.completedAt)
        assertEquals(1, database.dao().countAttempts(child.id))
        assertEquals(1, family.getProgress(child.id).single().successfulRecallCount)
        assertEquals(plan, journeys.today(child.id, JourneyType.MORNING))
    }

    @Test fun evidenceBeforeTheJourneyCannotApproveItsNewRecallStep() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9, 1)
        family.recordRecall(evidence(child.id, "old-recall", 1).copy(occurredAt = at.minusSeconds(1)))
        val plan = journeys.today(child.id, JourneyType.MORNING)
        assertEquals(JourneyStepKind.OLD_REVIEW, plan.currentItem?.kind)
        reject { journeys.completeFromStoredRecall(plan.key, checkNotNull(plan.currentItem).index) }
        assertEquals(plan, journeys.get(plan.key))
    }

    @Test fun fileReopenRestoresJourneyAnchorAndBedtimeCursorWithoutAutoplay() = runBlocking {
        val name = "journey-restart-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
            .allowMainThreadQueries().build()
        var durable = open()
        try {
            val child = QuranGardenRepository(durable).createChild("Restart seed", AgeBand.AGES_4_TO_6, 1)
            var store = repository(durable)
            val original = store.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
            val advanced = store.acknowledge(original.key, checkNotNull(original.currentItem).index)
            val anchor = anchor(child.id)
            store.saveAnchor(child.id, anchor)
            val cursor = CompanionState(CompanionSession(ChildId.parse(child.id), CompanionMode.BEDTIME,
                listOf(AyahKey(1, 1), AyahKey(1, 2)), 3), currentAyahIndex = 1, currentRepeatIndex = 2)
            store.saveCompanion(child.id, cursor)
            durable.close()
            durable = open()
            store = repository(durable)
            assertEquals(advanced, store.get(original.key))
            assertEquals(advanced, store.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 3))))
            assertEquals(listOf(anchor), store.anchors(child.id))
            assertEquals(cursor, store.companion(child.id))
            assertFalse(checkNotNull(store.companion(child.id)).autoPlayOnRestore)
            assertTrue(QuranGardenRepository(durable).getProgress(child.id).isEmpty())
        } finally {
            durable.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun childDeletionCascadesJourneysAnchorsAndCompanionOnlyForThatChild() = runBlocking {
        val a = family.createChild("A", AgeBand.AGES_7_TO_9)
        val b = family.createChild("B", AgeBand.AGES_7_TO_9)
        val aPlan = journeys.today(a.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        val bPlan = journeys.today(b.id, JourneyType.MORNING, listOf(AyahKey(1, 2)))
        journeys.saveAnchor(a.id, anchor(a.id))
        journeys.saveAnchor(b.id, anchor(b.id))
        journeys.saveCompanion(a.id, CompanionState(CompanionSession(ChildId.parse(a.id),
            CompanionMode.BEDTIME, listOf(AyahKey(1, 1)))))
        journeys.saveCompanion(b.id, CompanionState(CompanionSession(ChildId.parse(b.id),
            CompanionMode.DAY_COMPANION, listOf(AyahKey(1, 2)))))
        family.deleteChild(a.id)
        assertNull(journeys.get(aPlan.key))
        assertTrue(journeys.anchors(a.id).isEmpty())
        assertNull(journeys.companion(a.id))
        assertEquals(bPlan, journeys.get(bPlan.key))
        assertEquals(1, journeys.anchors(b.id).size)
        assertNotNull(journeys.companion(b.id))
    }

    @Test fun habitAndCompanionWritesRejectCrossChildOwnership() = runBlocking {
        val a = family.createChild("A", AgeBand.AGES_7_TO_9)
        val b = family.createChild("B", AgeBand.AGES_7_TO_9)
        reject { journeys.saveAnchor(a.id, anchor(b.id)) }
        reject { journeys.saveCompanion(a.id, CompanionState(CompanionSession(ChildId.parse(b.id),
            CompanionMode.BEDTIME, listOf(AyahKey(1, 1))))) }
        assertTrue(journeys.anchors(a.id).isEmpty())
        assertNull(journeys.companion(a.id))
    }

    @Test fun deniedParentCannotCreateAHabit() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        val guarded = JourneyRepository(database, parentIsAuthorized = { false })
        reject { guarded.saveAnchor(child.id, anchor(child.id)) }
        assertTrue(journeys.anchors(child.id).isEmpty())
    }

    @Test fun authorizationLostBeforeHabitCommitRollsBackTheWrite() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        var checks = 0
        val guarded = JourneyRepository(database, parentIsAuthorized = { ++checks == 1 })
        reject { guarded.saveAnchor(child.id, anchor(child.id)) }
        assertTrue(journeys.anchors(child.id).isEmpty())
    }

    @Test fun authorizationLostBeforeHabitDeletionCommitKeepsTheExistingAnchor() = runBlocking {
        val child = family.createChild("A", AgeBand.AGES_7_TO_9)
        val saved = anchor(child.id)
        journeys.saveAnchor(child.id, saved)
        var checks = 0
        val guarded = JourneyRepository(database, parentIsAuthorized = { ++checks == 1 })
        reject { guarded.deleteAnchor(child.id, saved.id) }
        assertEquals(listOf(saved), journeys.anchors(child.id))
    }

    private fun repository(db: QuranGardenDatabase, time: Instant = at) =
        JourneyRepository(db, Clock.fixed(time, ZoneId.of("UTC")), zone, catalogProvider = { catalog })

    private fun evidence(childId: String, eventId: String, ayah: Int) = RecallEvidence(eventId,
        ProgressKey(ChildId.parse(childId), AyahKey(1, ayah)), true, true, true, at)

    private fun anchor(childId: String) = HabitAnchor(UUID.randomUUID(), ChildId.parse(childId),
        HabitAnchorType.AFTER_BREAKFAST, "بعد الإفطار", "After breakfast", LocalTime.of(8, 30),
        true, JourneyType.MORNING)

    private suspend fun reject(block: suspend () -> Any?) {
        try { block(); fail("Expected rejected journey operation") }
        catch (failure: IllegalArgumentException) { assertNotNull(failure.message) }
        catch (failure: IllegalStateException) { assertNotNull(failure.message) }
    }
}
