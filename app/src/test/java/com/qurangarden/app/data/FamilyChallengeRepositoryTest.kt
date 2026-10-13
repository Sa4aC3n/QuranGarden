package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.app.sync.RoomFamilySyncStore
import com.qurangarden.core.journey.*
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.*
import java.time.Instant
import java.util.UUID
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
class FamilyChallengeRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var learning: QuranGardenRepository
    private lateinit var challenges: FamilyChallengeRepository
    private lateinit var familyId: UUID
    private val at = Instant.parse("2030-01-01T09:00:00Z")
    private val challengeId = UUID.fromString("00000000-0000-4000-8000-000000000010")
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase(); bind()
    }
    @After fun close() { database.close() }
    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
    private fun bind() {
        learning = QuranGardenRepository(database)
        challenges = FamilyChallengeRepository(database, database.familyChallengeDao())
        familyId = UUID.fromString(database.syncDao().identity().familyId)
    }
    private suspend fun child(name: String = "Fixture alpha") = learning.createChild(name, AgeBand.AGES_7_TO_9).id
    private suspend fun create(childId: String, target: Int = 3) {
        challenges.create(familyId, childId, challengeId, FamilyChallengeFocus.VERIFIED_RECALL, 7, target, at) {}
    }
    private suspend fun invite(childId: String, alias: String = "Green Palm", target: Int = 3): UUID {
        val id = UUID.randomUUID()
        challenges.invite(familyId, childId, challengeId, id, UUID.randomUUID(), alias, target, at.plusSeconds(1)) {}
        return id
    }
    private suspend fun accept(childId: String, invitationId: UUID, target: Int = 3) {
        val invite = challenges.state(familyId, childId) {}.ledger.invitation(invitationId)
        challenges.accept(familyId, childId, invitationId, invite.code, target, at.plusSeconds(2)) {}
    }
    private suspend fun active(childId: String, alias: String = "Green Palm", target: Int = 3): UUID {
        create(childId, target)
        return invite(childId, alias, target).also { accept(childId, it, target) }
    }
    private fun recall(childId: String, key: String, time: Instant = at.plusSeconds(3)) = RecallEvidence(key,
        ProgressKey(ChildId.parse(childId), AyahKey(1, 1)), true, true, true, time)
    private suspend fun state(childId: String) = challenges.state(familyId, childId) {}
    private suspend fun score(childId: String): Int {
        val state = state(childId)
        return FamilyChallenges.privateLeaderboard(state.ledger, FamilyChallengeActor.Parent(familyId, familyId),
            challengeId, at.plusSeconds(10), state.evidence).single { it.childId.toString() == childId }.completed
    }
    private suspend fun rejects(block: suspend () -> Unit) {
        try { block(); fail("Unauthorized or stale challenge mutation must fail.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }

    @Test fun actualCreditAutoContributesAtomicallyWhileEarlyUnconfirmedAndFailedPracticeCannotInflateScore() = runBlocking {
        val child = child(); val invite = active(child)
        learning.recordRecall(recall(child, "first"))
        learning.recordRecall(recall(child, "second", at.plusSeconds(3).plusMillis(1)))
        assertEquals(2, score(child))
        val early = learning.recordRecall(recall(child, "early", at.plusSeconds(4)))
        assertTrue(early.applied); assertEquals(2, early.progress.successfulRecallCount)
        learning.recordRecall(recall(child, "unconfirmed", at.plusSeconds(5)).copy(parentConfirmed = false))
        learning.recordRecall(recall(child, "failed", at.plusSeconds(6)).copy(recalledWithoutText = false))
        challenges.submitStoredEvidence(familyId, child, invite, at.plusSeconds(7)) {}
        assertEquals(2, score(child)); assertEquals(2, state(child).ledger.contributions.size)
    }

    @Test fun consentRevocationBeforeCommitRollsBackChallengeAndFamilyClock() = runBlocking {
        val child = child(); val before = database.syncDao().identity().sequence
        var checks = 0
        rejects { challenges.create(familyId, child, challengeId, FamilyChallengeFocus.VERIFIED_RECALL,
            7, 3, at) { check(++checks == 1) } }
        assertNull(database.familyChallengeDao().get(familyId.toString()))
        assertEquals(before, database.syncDao().identity().sequence)
        assertEquals(2, checks)
    }

    @Test fun foreignFamilyAndDeletedOrOtherChildCannotAcceptOrActForParticipant() = runBlocking {
        val child = child(); val other = child("Fixture beta")
        val invitation = active(child)
        val before = database.familyChallengeDao().get(familyId.toString())!!.ledger.copyOf()
        rejects { challenges.state(UUID.randomUUID(), child) {} }
        rejects { challenges.leave(familyId, other, invitation, UUID.randomUUID(), at.plusSeconds(8)) {} }
        rejects { challenges.revoke(familyId, other, invitation, UUID.randomUUID(), at.plusSeconds(8)) {} }
        assertArrayEquals(before, database.familyChallengeDao().get(familyId.toString())!!.ledger)
        learning.deleteChild(child)
        rejects { challenges.accept(familyId, child, invitation, "a".repeat(64), 3, at.plusSeconds(8)) {} }
    }

    @Test fun freshParentAliasConsentRejectsCurrentChildRealNamesAndContactDetails() = runBlocking {
        val child = child(); create(child)
        rejects { invite(child, "Fixture Palm") }
        rejects { invite(child, "alpha@example.com") }
        assertTrue(state(child).ledger.invitations.isEmpty())
    }

    @Test fun synchronizedGoalChangeCannotAlterTheInvitationThatParentActuallyApproved() = runBlocking {
        val child = child(); create(child)
        challenges.updateGoal(familyId, child, challengeId, UUID.randomUUID(), 4, 3, at.plusMillis(500)) {}
        rejects { invite(child, target = 3) }
        assertTrue(state(child).ledger.invitations.isEmpty())
        val invitation = invite(child, target = 4)
        rejects { accept(child, invitation, 3) }
        assertTrue(state(child).ledger.acceptances.isEmpty())
        accept(child, invitation, 4)
        assertEquals(4, state(child).ledger.target(challengeId))
    }

    @Test fun retryUsesSameImmutableInvitationCodeAndConsentRatherThanRegeneratingThem() = runBlocking {
        val child = child(); create(child)
        val invitationId = UUID.randomUUID(); val consentId = UUID.randomUUID()
        val first = challenges.invite(familyId, child, challengeId, invitationId, consentId,
            "Green Palm", 3, at.plusSeconds(1)) {}
        val sequence = database.syncDao().identity().sequence
        val retry = challenges.invite(familyId, child, challengeId, invitationId, consentId,
            "Green Palm", 3, at.plusSeconds(1)) {}
        assertEquals(first, retry)
        assertEquals(first.invitation(invitationId).code, retry.invitation(invitationId).code)
        assertEquals(sequence, database.syncDao().identity().sequence)
    }

    @Test fun optedOutParticipantNeverReceivesNewAutomaticContributions(): Unit = runBlocking {
        val child = child(); val invitation = active(child)
        learning.recordRecall(recall(child, "before-leave"))
        challenges.leave(familyId, child, invitation, UUID.randomUUID(), at.plusSeconds(4)) {}
        learning.recordRecall(recall(child, "after-leave", at.plusSeconds(5)))
        assertEquals(1, state(child).ledger.contributions.size)
        rejects { challenges.submitStoredEvidence(familyId, child, invitation, at.plusSeconds(8)) {} }
        val current = state(child)
        assertThrows(IllegalArgumentException::class.java) {
            FamilyChallenges.privateLeaderboard(current.ledger, FamilyChallengeActor.Child(familyId, ChildId.parse(child)),
                challengeId, at.plusSeconds(10), current.evidence)
        }
    }

    @Test fun deletingOneChildPermanentlyErasesOnlyThatAliasAndLeavesSiblingLearningAndMembership() = runBlocking {
        val child = child(); val sibling = child("Fixture beta")
        active(child)
        val siblingInvite = invite(sibling, "Blue River"); accept(sibling, siblingInvite)
        learning.recordRecall(recall(child, "child-event")); learning.recordRecall(recall(sibling, "sibling-event"))
        learning.deleteChild(child)
        val remaining = state(sibling).ledger
        assertEquals(listOf(ChildId.parse(sibling)), remaining.invitations.map { it.childId })
        assertEquals(setOf(ChildId.parse(child)), remaining.deletedChildren)
        assertFalse(database.familyChallengeDao().get(familyId.toString())!!.ledger.toString(Charsets.ISO_8859_1).contains("Green Palm"))
        assertEquals(1, score(sibling)); assertEquals(1, learning.getProgress(sibling).single().successfulRecallCount)
    }

    @Test fun childDeleteRollbackPreservesPrivateAggregateAlongsideAllLearningRowsAndRevisionClock() = runBlocking {
        val child = child(); active(child); learning.recordRecall(recall(child, "actual"))
        val before = database.familyChallengeDao().get(familyId.toString())!!.ledger.copyOf()
        val sequence = database.syncDao().identity().sequence; var checks = 0
        rejects { learning.deleteChild(child) { check(++checks == 1) } }
        assertNotNull(learning.getChild(child)); assertEquals(1, score(child))
        assertArrayEquals(before, database.familyChallengeDao().get(familyId.toString())!!.ledger)
        assertEquals(sequence, database.syncDao().identity().sequence)
    }

    @Test fun completedTargetStopsAddingReferencesWhileActualLearningCreditContinuesNormally() = runBlocking {
        val child = child(); val invitation = active(child, target = 1)
        learning.recordRecall(recall(child, "first")); learning.recordRecall(recall(child, "second", at.plusSeconds(4)))
        challenges.submitStoredEvidence(familyId, child, invitation, at.plusSeconds(5)) {}
        assertEquals(1, score(child)); assertEquals(1, state(child).ledger.contributions.size)
        assertEquals(2, learning.getProgress(child).single().successfulRecallCount)
    }

    @Test fun sourceLevelTwoDatabaseAdoptionAndStaleRestoreRetainOnlyLiveFamilyParticipants() = runBlocking {
        val child = child(); val sibling = child("Fixture beta")
        active(child); val invite = invite(sibling, "Blue River"); accept(sibling, invite)
        learning.recordRecall(recall(child, "child-event")); learning.recordRecall(recall(sibling, "sibling-event"))
        val catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        val store = RoomFamilySyncStore(database, catalog) { true }
        val stale = store.snapshot()
        learning.deleteChild(child)
        val deleted = store.snapshot()
        val other = newDatabase()
        try {
            val otherStore = RoomFamilySyncStore(other, catalog) { true }
            otherStore.restore(deleted, approvedForeignImport = true, adoptForeignFamily = true)
            otherStore.restore(stale)
            val merged = otherStore.snapshot()
            assertEquals(listOf(sibling), merged.children.map { it.id })
            assertEquals(listOf(ChildId.parse(sibling)), merged.familyChallenges!!.invitations.map { it.childId })
            assertFalse(FamilyChallengeCodec.encode(merged.familyChallenges!!).toString(Charsets.ISO_8859_1).contains("Green Palm"))
            assertEquals(1, merged.rewardGrants.size)
        } finally { other.close() }
    }

    @Test fun trackedDirectChildDeletionIsReconciledBeforeBackupAndErasedFromStoredBlob() = runBlocking {
        val child = child(); val sibling = child("Fixture beta")
        active(child); val invite = invite(sibling, "Blue River"); accept(sibling, invite)
        database.dao().deleteChild(child)
        val catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        val snapshot = RoomFamilySyncStore(database, catalog) { true }.snapshot()
        assertEquals(setOf(ChildId.parse(child)), snapshot.familyChallenges!!.deletedChildren)
        assertEquals(listOf(ChildId.parse(sibling)), snapshot.familyChallenges!!.invitations.map { it.childId })
        assertFalse(database.familyChallengeDao().get(familyId.toString())!!.ledger.toString(Charsets.ISO_8859_1).contains("Green Palm"))
        assertEquals(database.syncDao().identity().sequence, snapshot.sequence)
    }

    @Test fun optionalSharingCapacityDoesNotRollBackActualRecallProgressOrEarnedStars() = runBlocking {
        val child = child(); active(child)
        val before = database.familyChallengeDao().get(familyId.toString())!!.ledger.copyOf()
        val boundedLearning = QuranGardenRepository(database, automaticChallengeRecordBudget = 3)
        val result = boundedLearning.recordRecall(recall(child, "actual-at-capacity"))
        assertTrue(result.applied); assertEquals(1, result.progress.successfulRecallCount)
        assertEquals(1, database.parentRewardDao().grants(child).size)
        assertEquals(1, database.dao().countAttempts(child))
        assertArrayEquals(before, database.familyChallengeDao().get(familyId.toString())!!.ledger)
        assertTrue(state(child).sharingDeferred)
        assertTrue(state(child).ledger.contributions.isEmpty())
    }

    @Test fun MoreThanOneHundredThousandUnrelatedFailedAttemptsCannotBlockNewCreditedReviewOrSharing() = runBlocking {
        val child = child(); active(child)
        database.withTransaction {
            val identity = database.syncDao().identity(); identity.suppressTracking = true
            database.syncDao().upsertIdentity(identity)
            database.openHelper.writableDatabase.execSQL("""
                WITH RECURSIVE fixture(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM fixture WHERE n<100000)
                INSERT INTO recall_attempts(eventId,childId,surah,ayah,recalledWithoutText,connectedRecall,parentConfirmed,occurredAtMillis)
                SELECT 'failed-history-' || n, ?, 1, 1, 0, 0, 0, ? FROM fixture
            """.trimIndent(), arrayOf(child, at.minusSeconds(1).toEpochMilli()))
            identity.suppressTracking = false; database.syncDao().upsertIdentity(identity)
        }
        val result = learning.recordRecall(recall(child, "real-new-credit"))
        assertTrue(result.applied); assertEquals(1, result.progress.successfulRecallCount)
        assertEquals(100_002, database.dao().countAttempts(child))
        assertEquals(1, database.parentRewardDao().grants(child).size)
        assertEquals(1, state(child).ledger.contributions.size)
        assertEquals(1, score(child))
    }
}
