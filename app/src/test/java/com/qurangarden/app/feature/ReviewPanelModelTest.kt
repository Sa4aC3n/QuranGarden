package com.qurangarden.app.feature

import com.qurangarden.core.journey.JourneyGenerator
import com.qurangarden.core.journey.JourneyKey
import com.qurangarden.core.journey.JourneyStepKind
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.learning.ReviewTiming
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** Pure presentation boundary tests; these do not pretend to exercise the PIN or Compose UI. */
class ReviewPanelModelTest {
    private val alice = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val bob = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-10T09:00:00Z")

    @Test
    fun centerMatchesActualNewJourneyTargetsIncludingFutureAndUnscheduledCare() {
        val progress = listOf(
            progress(1, due = now.minusSeconds(7_200)),
            progress(2, status = MemorizationStatus.NEEDS_REVIEW, due = now.plusSeconds(3_600)),
            progress(3, failures = 1, due = now.minusSeconds(3_600)),
            progress(4, failures = 1, due = null),
            progress(5, due = now.plusSeconds(600)),
            progress(6, status = MemorizationStatus.NEW, due = null, successes = 0),
        )
        val panel = ReviewPanelModel.prepare(alice.toString(), progress.reversed(), now)
        val zone = ZoneId.of("Africa/Cairo")
        val journey = JourneyGenerator.generate(
            JourneyKey(alice, now.atZone(zone).toLocalDate(), JourneyType.MORNING),
            now, zone, progress, emptyList(), dailyQuantity = 10,
        )
        val expected = listOf(3, 4, 2, 1).map { AyahKey(2, it) }
        assertEquals(expected, panel.recommendations.map { it.progress.ayah })
        assertEquals(expected, journey.items.single { it.kind == JourneyStepKind.OLD_REVIEW }.targetAyahs)
        assertEquals(expected, JourneyGenerator.reviewQueue(progress, now).map { it.ayah })
        assertEquals(now.plusSeconds(600), panel.nextScheduledAt)
    }

    @Test
    fun rebuildingAfterChildSwitchHasOnlyTheNewOwnerAndItsSchedule() {
        val alicePanel = ReviewPanelModel.prepare(alice.toString(), listOf(progress(1)), now)
        val bobProgress = listOf(progress(7, child = bob), progress(8, child = bob, due = now.plusSeconds(900)))
        val bobPanel = ReviewPanelModel.prepare(bob.toString(), bobProgress, now)
        assertTrue(alicePanel.belongsTo(alice.toString()))
        assertFalse(alicePanel.belongsTo(bob.toString()))
        assertEquals(bob, bobPanel.childId)
        assertEquals(listOf(AyahKey(2, 7)), bobPanel.recommendations.map { it.progress.ayah })
        assertTrue(bobPanel.recommendations.all { it.progress.childId == bob })
        assertEquals(now.plusSeconds(900), bobPanel.nextScheduledAt)
        assertEquals(listOf(AyahKey(2, 1)), alicePanel.recommendations.map { it.progress.ayah })
    }

    @Test
    fun wrongSelectedOwnerIsRejectedEvenWhenEveryRecordWouldBeEligible() {
        assertThrows(IllegalArgumentException::class.java) {
            ReviewPanelModel.prepare(alice.toString(), listOf(progress(1, child = bob)), now)
        }
    }

    @Test
    fun mixedOwnersAreRejectedBeforeIneligibleRecordsCanBeFilteredOut() {
        assertThrows(IllegalArgumentException::class.java) {
            ReviewPanelModel.prepare(alice.toString(), listOf(progress(1), progress(2, child = bob,
                due = now.plusSeconds(1_000))), now)
        }
    }

    @Test
    fun duplicateEligibleAyahsCannotCreateRepeatedReviewCards() {
        val original = progress(1)
        assertThrows(IllegalArgumentException::class.java) {
            ReviewPanelModel.prepare(alice.toString(), listOf(original, original.copy(recentFailureCount = 1)), now)
        }
    }

    @Test
    fun duplicateFutureAyahsCannotHideBehindAnEmptyImmediateQueue() {
        val future = progress(1, due = now.plusSeconds(1_000))
        assertThrows(IllegalArgumentException::class.java) {
            ReviewPanelModel.prepare(alice.toString(), listOf(future, future), now)
        }
    }

    @Test
    fun progressCannotBePresentedWithoutASelectedChild() {
        assertThrows(IllegalArgumentException::class.java) {
            ReviewPanelModel.prepare(null, listOf(progress(1)), now)
        }
    }

    @Test
    fun emptyModelNeverMatchesAnOwnerAndSelectedEmptyModelKeepsItsOwner() {
        val empty = ReviewPanelModel.prepare(null, emptyList(), now)
        assertNull(empty.childId)
        assertTrue(empty.recommendations.isEmpty())
        assertNull(empty.nextScheduledAt)
        assertFalse(empty.belongsTo(null))
        assertFalse(empty.belongsTo(alice.toString()))
        val selected = ReviewPanelModel.prepare(alice.toString(), emptyList(), now)
        assertTrue(selected.belongsTo(alice.toString()))
        assertFalse(selected.belongsTo(bob.toString()))
        assertFalse(selected.belongsTo("invalid-child"))
        assertTrue(selected.recommendations.isEmpty())
    }

    @Test
    fun futureFooterSkipsTheEarlierScheduleOfAnAyahAlreadySuggestedNow() {
        val immediateCare = progress(1, failures = 1, due = now.plusSeconds(5))
        val healthyLater = progress(2, due = now.plusSeconds(600))
        val healthyLatest = progress(3, due = now.plusSeconds(900))
        val panel = ReviewPanelModel.prepare(alice.toString(), listOf(immediateCare, healthyLatest, healthyLater), now)
        assertEquals(listOf(AyahKey(2, 1)), panel.recommendations.map { it.progress.ayah })
        assertEquals(ReviewTiming.FUTURE, panel.recommendations.single().timing)
        assertEquals(now.plusSeconds(600), panel.nextScheduledAt)
    }

    @Test
    fun futureFooterIsAbsentWhenEveryScheduledAyahIsAlreadySuggestedNow() {
        val panel = ReviewPanelModel.prepare(alice.toString(), listOf(
            progress(1, status = MemorizationStatus.NEEDS_REVIEW, due = now.plusSeconds(5)),
            progress(2, failures = 1, due = null),
        ), now)
        assertEquals(2, panel.recommendations.size)
        assertNull(panel.nextScheduledAt)
    }

    @Test
    fun timeRefreshMovesFutureToDueNowThenOverdueWithoutChangingTheStoredSchedule() {
        val dueAt = now.plusSeconds(60)
        val stored = progress(1, due = dueAt)
        val before = ReviewPanelModel.prepare(alice.toString(), listOf(stored), now)
        val exact = ReviewPanelModel.prepare(alice.toString(), listOf(stored), dueAt)
        val after = ReviewPanelModel.prepare(alice.toString(), listOf(stored), dueAt.plusNanos(1))
        assertTrue(before.recommendations.isEmpty())
        assertEquals(dueAt, before.nextScheduledAt)
        assertEquals(ReviewTiming.DUE_NOW, exact.recommendations.single().timing)
        assertNull(exact.nextScheduledAt)
        assertEquals(ReviewTiming.OVERDUE, after.recommendations.single().timing)
        assertEquals(stored, exact.recommendations.single().progress)
        assertEquals(stored, after.recommendations.single().progress)
        assertEquals(dueAt, stored.nextReviewAt)
        assertEquals(3, stored.successfulRecallCount)
    }

    @Test
    fun preparingAndRetainingThePanelDoesNotMutateInputOrExposeAWritableRecommendationList() {
        val source = mutableListOf(progress(1), progress(2, failures = 1))
        val original = source.toList()
        val panel = ReviewPanelModel.prepare(alice.toString(), source, now)
        assertEquals(original, source)
        assertEquals(listOf(AyahKey(2, 2), AyahKey(2, 1)), panel.recommendations.map { it.progress.ayah })
        source.clear()
        assertEquals(2, panel.recommendations.size)
        assertThrows(UnsupportedOperationException::class.java) {
            (panel.recommendations as MutableList<*>).clear()
        }
        assertEquals(original.toSet(), panel.recommendations.map { it.progress }.toSet())
    }

    @Test
    fun parentPreviewIsBoundedWhileTheFullCenterAndJourneyQueueStayIntact() {
        val source = (1..12).map { progress(it) }.reversed()
        val panel = ReviewPanelModel.prepare(alice.toString(), source, now)
        assertEquals(12, panel.recommendations.size)
        assertEquals(5, panel.parentPreview.size)
        assertEquals((1..5).map { AyahKey(2, it) }, panel.parentPreview.map { it.progress.ayah })
        assertEquals((1..12).map { AyahKey(2, it) }, panel.recommendations.map { it.progress.ayah })
        assertEquals(panel.recommendations.map { it.progress }, JourneyGenerator.reviewQueue(source, now))
        assertThrows(UnsupportedOperationException::class.java) {
            (panel.parentPreview as MutableList<*>).clear()
        }
        assertEquals(12, panel.recommendations.size)
    }

    private fun progress(
        ayah: Int,
        child: ChildId = alice,
        status: MemorizationStatus = MemorizationStatus.MEMORIZED,
        due: Instant? = now,
        failures: Int = 0,
        successes: Int = 3,
    ) = AyahProgress(child, AyahKey(2, ayah), status,
        firstLearnedAt = now.minusSeconds(86_400), lastRecallAt = now.minusSeconds(100),
        lastReviewedAt = now.minusSeconds(100), successfulRecallCount = successes,
        recentFailureCount = failures, difficultyScore = 0.0, nextReviewAt = due,
        updatedAt = now.minusSeconds(86_400))
}
