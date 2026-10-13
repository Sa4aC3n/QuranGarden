package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.core.learning.*
import com.qurangarden.core.model.*
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Executed only after the separately checked Room v5/review-credit integration. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ParentRewardRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var family: QuranGardenRepository
    private lateinit var rewards: ParentRewardRepository
    private val at = Instant.parse("2030-01-01T09:00:00Z")
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase(); bind()
    }
    @After fun close() { database.close() }
    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
    private fun bind() { family = QuranGardenRepository(database); rewards = ParentRewardRepository(database) }

    @Test fun actualReviewCreditIssuesStarsAtomicallyAndAttemptInsertionAloneNeverDoes() = runBlocking {
        val child = child()
        val first = evidence(child, "first", at)
        assertTrue(family.recordRecall(first).applied)
        assertEquals(1, rewards.wallet(child).totalEarnedStars)
        assertFalse(family.recordRecall(first).applied)
        assertEquals(1, rewards.wallet(child).grants.size)
        family.recordRecall(evidence(child, "second", at.plusMillis(1)))
        assertEquals(2, rewards.wallet(child).totalEarnedStars)
        val early = family.recordRecall(evidence(child, "too-early", at.plusSeconds(1)))
        assertTrue(early.applied) // Durable event insertion is not ReviewResult.creditedRecall.
        assertEquals(2, early.progress.successfulRecallCount)
        assertEquals(2, rewards.wallet(child).totalEarnedStars)
        family.recordRecall(evidence(child, "unconfirmed", at.plusSeconds(2)).copy(parentConfirmed = false))
        family.recordRecall(evidence(child, "failed", at.plusSeconds(3)).copy(recalledWithoutText = false))
        assertEquals(2, rewards.wallet(child).totalEarnedStars)
        assertEquals(listOf(1, 2), rewards.wallet(child).grants.map { it.creditedRecallCount })
    }

    @Test fun revokingSessionConfirmationAfterCreditRollsBackRecallProgressGrantAndEveryRevision() = runBlocking {
        val child = child()
        family.saveSession(child, SessionRecord(child, 1, 1, 1, "VERIFY", recallSuccess = true,
            linked = true, startedAtMillis = at.minusSeconds(1).toEpochMilli()))
        val sequence = database.syncDao().identity().sequence
        val revisions = database.syncDao().revisions().size
        var checks = 0
        rejects { family.completeSession(child, at.minusSeconds(1).toEpochMilli(), at.toEpochMilli()) {
            check(++checks == 1) { "Parent grant expired" }
        } }
        assertTrue(rewards.wallet(child).grants.isEmpty()); assertTrue(family.getProgress(child).isEmpty())
        assertEquals(0, database.dao().countAttempts(child))
        assertEquals("VERIFY", family.getSession(child)!!.step)
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertEquals(revisions, database.syncDao().revisions().size)
    }

    @Test fun grantsNeedAnActualCreditTransactionAndMatchingDurableAttemptProgressAndOrdinal() = runBlocking {
        val child = child()
        val commit = family.recordRecall(evidence(child, "credited", at))
        val result = ReviewResult("credited", commit.progress, true)
        rejects { rewards.recordCreditedReviewInside(result) }
        assertFalse(database.withTransaction { rewards.recordCreditedReviewInside(result) })
        rejects { database.withTransaction { rewards.recordCreditedReviewInside(result.copy(eventId = "not-stored")) } }
        rejects { database.withTransaction { rewards.recordCreditedReviewInside(result.copy(
            progress = result.progress.copy(successfulRecallCount = 99))) } }
        assertEquals(1, rewards.wallet(child).totalEarnedStars)
    }

    @Test fun legacyHistoricalRecallTimesRemainSupportedAndFactoryNormalizesOnlyActualSourcePrecision() = runBlocking {
        val child = child()
        val historical = Instant.parse("2020-01-01T09:00:00Z").plusNanos(123456)
        family.recordRecall(evidence(child, "legacy-time", historical))
        val grant = rewards.wallet(child).grants.single()
        assertEquals(Instant.ofEpochMilli(historical.toEpochMilli()), grant.occurredAt)
        assertEquals(1, grant.creditedRecallCount)
    }

    @Test fun historicalProgressAndAttemptsAreNeverBackfilledIntoStarsAndOnlyNewActualCreditEarnsOne() = runBlocking {
        val child = child()
        listOf(at, at.plusMillis(1), at.plusSeconds(86_400)).forEachIndexed { index, time ->
            database.dao().insertAttempt(RecallAttemptEntity().also {
                it.eventId = "historical-$index"; it.childId = child; it.surah = 1; it.ayah = 1
                it.recalledWithoutText = true; it.connectedRecall = true; it.parentConfirmed = true
                it.occurredAtMillis = time.toEpochMilli()
            })
        }
        database.dao().upsertProgress(ProgressEntity().also {
            it.childId = child; it.surah = 1; it.ayah = 1; it.status = "STABLE"
            it.firstLearnedAtMillis = at.toEpochMilli(); it.lastRecallAtMillis = at.plusSeconds(86_400).toEpochMilli()
            it.lastReviewedAtMillis = it.lastRecallAtMillis; it.successfulRecallCount = 3
            it.nextReviewAtMillis = at.plusSeconds(4 * 86_400).toEpochMilli()
            it.updatedAtMillis = at.plusSeconds(86_400).toEpochMilli(); it.reviewAlgorithmVersion = 1
        })
        assertEquals(0, rewards.wallet(child).totalEarnedStars)
        family.recordRecall(evidence(child, "new-due-review", at.plusSeconds(5 * 86_400)))
        val wallet = rewards.wallet(child)
        assertEquals(1, wallet.totalEarnedStars)
        assertEquals(4, wallet.grants.single().creditedRecallCount)
        assertEquals("new-due-review", wallet.grants.single().recallEventId)
    }

    @Test fun definitionEditsAndArchivePreserveOriginalRequestSnapshotAndIdenticalCallbackDoesNotSpendTwice() = runBlocking {
        val child = child(); credit(child)
        val id = UUID.randomUUID()
        rewards.saveDefinition(child, id, ParentRewardDraft(ParentRewardKind.FAMILY_TIME, "Read together", 1), at) { }
        val request = UUID.randomUUID()
        rewards.request(child, id, request, at.plusSeconds(1)) { }
        rewards.saveDefinition(child, id, ParentRewardDraft(ParentRewardKind.GIFT, "Choose a book", 2), at.plusSeconds(2)) { }
        rewards.archive(child, id, at.plusSeconds(3)) { }
        val replay = rewards.request(child, id, request, at.plusSeconds(1)) { }
        assertEquals(1, replay.redemptions.size)
        assertEquals("Read together", replay.redemptions.single().title)
        assertEquals(1, replay.redemptions.single().costStars)
        assertEquals(0, replay.availableStars)
        assertFalse(rewards.inventory(child).definitions.single().active)
        rejects { rewards.request(child, id, UUID.randomUUID(), at.plusSeconds(4)) { } }
    }

    @Test fun definitionRevisionAndImmutableRequestDecisionIdentityCollisionsFailClosed() = runBlocking {
        val child = child(); credit(child)
        val id = definition(child)
        rejects { rewards.saveDefinition(child, id, ParentRewardDraft(ParentRewardKind.GIFT, "Changed", 2), at) { } }
        val request = UUID.randomUUID()
        rewards.request(child, id, request, at.plusSeconds(1)) { }
        rejects { rewards.saveDefinition(child, request, ParentRewardDraft(ParentRewardKind.GIFT, "Collision", 1), at.plusSeconds(2)) { } }
        rejects { rewards.approve(child, request, id, at.plusSeconds(2)) { } }
        rejects { rewards.request(child, id, request, at.plusSeconds(2)) { } }
        val decision = UUID.randomUUID()
        rewards.approve(child, request, decision, at.plusSeconds(2)) { }
        rejects { rewards.cancel(child, request, decision, at.plusSeconds(2)) { } }
        assertEquals(1, rewards.wallet(child).decisions.size)
    }

    @Test fun deliveryNeedsFreshExplicitApprovalAndCannotBeAutoFulfilledOrRefundedByCancel() = runBlocking {
        val child = child(); credit(child); val id = definition(child)
        val request = UUID.randomUUID(); rewards.request(child, id, request, at.plusSeconds(1)) { }
        rejects { rewards.deliver(child, request, UUID.randomUUID(), at.plusSeconds(2)) { } }
        val approval = UUID.randomUUID()
        rewards.approve(child, request, approval, at.plusSeconds(2)) { }
        assertEquals(ParentRewardRedemptionStatus.APPROVED, rewards.wallet(child).status(request))
        val delivery = UUID.randomUUID()
        val delivered = rewards.deliver(child, request, delivery, at.plusSeconds(3)) { }
        assertEquals(ParentRewardRedemptionStatus.DELIVERED, delivered.status(request))
        assertEquals(approval, delivered.decisions.single { it.id == delivery }.approvalId)
        val retry = rewards.deliver(child, request, delivery, at.plusSeconds(3)) { }
        assertEquals(2, retry.decisions.size); assertEquals(0, retry.availableStars)
        rejects { rewards.cancel(child, request, UUID.randomUUID(), at.plusSeconds(4)) { } }
    }

    @Test fun cancellationsReleaseOnlyUnspentHeldStarsAndConcurrentReservationsStayNonnegative() = runBlocking {
        val child = child(); credit(child); val id = definition(child)
        val first = UUID.randomUUID(); rewards.request(child, id, first, at.plusSeconds(1)) { }
        rejects { rewards.request(child, id, UUID.randomUUID(), at.plusSeconds(2)) { } }
        val original = rewards.wallet(child).redemptions.single()
        val remote = original.copy(id = UUID.randomUUID(), requestedAt = at.plusSeconds(2))
        database.parentRewardDao().insertRedemption(remote.toRewardEntity())
        val conflict = rewards.wallet(child)
        assertEquals(0, conflict.availableStars)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, conflict.status(first))
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, conflict.status(remote.id))
        rejects { rewards.approve(child, first, UUID.randomUUID(), at.plusSeconds(3)) { } }
        rewards.cancel(child, remote.id, UUID.randomUUID(), at.plusSeconds(3)) { }
        assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, rewards.wallet(child).status(first))
        rewards.cancel(child, first, UUID.randomUUID(), at.plusSeconds(4)) { }
        assertEquals(1, rewards.wallet(child).availableStars)
    }

    @Test fun rawOfflineEventAliasesReserveOneActualCreditSlotAndNeverEarnOrSpendExtraStars() = runBlocking {
        val child = child(); credit(child); val id = definition(child)
        val original = rewards.wallet(child).grants.single()
        val remoteGrant = original.copy(recallEventId = "remote-alias")
        database.parentRewardDao().insertGrant(remoteGrant.toRewardEntity())
        assertEquals(1, rewards.wallet(child).totalEarnedStars)
        val request = UUID.randomUUID(); rewards.request(child, id, request, at.plusSeconds(1)) { }
        val aliasRequest = ParentRewardRedemption(UUID.randomUUID(), ChildId.parse(child), id,
            ParentRewardKind.FAMILY_TIME, "Read together", 1, setOf(remoteGrant.key), at.plusSeconds(1))
        database.parentRewardDao().insertRedemption(aliasRequest.toRewardEntity())
        val wallet = rewards.wallet(child)
        assertEquals(0, wallet.availableStars)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, wallet.status(request))
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, wallet.status(aliasRequest.id))
    }

    @Test fun remoteDeliveryCancellationConflictKeepsClaimsHeldForParentResolution() = runBlocking {
        val child = child(); credit(child); val id = definition(child)
        val request = UUID.randomUUID(); rewards.request(child, id, request, at.plusSeconds(1)) { }
        rewards.approve(child, request, UUID.randomUUID(), at.plusSeconds(2)) { }
        rewards.deliver(child, request, UUID.randomUUID(), at.plusSeconds(3)) { }
        database.parentRewardDao().insertDecision(ParentRewardDecision(UUID.randomUUID(), ChildId.parse(child), request,
            ParentRewardDecisionKind.CANCEL, at.plusSeconds(4)).toRewardEntity())
        val wallet = rewards.wallet(child)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, wallet.status(request))
        assertEquals(0, wallet.availableStars)
        rejects { rewards.cancel(child, request, UUID.randomUUID(), at.plusSeconds(5)) { } }
    }

    @Test fun everyParentMutationAndChildRequestChecksFreshScopeAgainBeforeCommit() = runBlocking {
        val child = child(); credit(child)
        var checks = 0
        val badDefinition = UUID.randomUUID()
        val sequence = database.syncDao().identity().sequence
        rejects { rewards.saveDefinition(child, badDefinition,
            ParentRewardDraft(ParentRewardKind.GIFT, "Rollback", 1), at) { check(++checks == 1) } }
        assertTrue(rewards.inventory(child).definitions.isEmpty())
        assertEquals(sequence, database.syncDao().identity().sequence)
        val id = definition(child)
        checks = 0
        rejects { rewards.archive(child, id, at.plusSeconds(1)) { check(++checks == 1) } }
        assertTrue(rewards.inventory(child).definitions.single().active)
        val request = UUID.randomUUID(); checks = 0
        rejects { rewards.request(child, id, request, at.plusSeconds(1)) { check(++checks == 1) } }
        assertTrue(rewards.wallet(child).redemptions.isEmpty())
        rewards.request(child, id, request, at.plusSeconds(1)) { }
        val approval = UUID.randomUUID(); checks = 0
        rejects { rewards.approve(child, request, approval, at.plusSeconds(2)) { check(++checks == 1) } }
        assertTrue(rewards.wallet(child).decisions.isEmpty())
        rewards.approve(child, request, approval, at.plusSeconds(2)) { }
        checks = 0
        rejects { rewards.deliver(child, request, UUID.randomUUID(), at.plusSeconds(3)) { check(++checks == 1) } }
        assertEquals(ParentRewardRedemptionStatus.APPROVED, rewards.wallet(child).status(request))
        checks = 0
        rejects { rewards.cancel(child, request, UUID.randomUUID(), at.plusSeconds(3)) { check(++checks == 1) } }
        assertEquals(ParentRewardRedemptionStatus.APPROVED, rewards.wallet(child).status(request))
    }

    @Test fun cancellationAfterDecisionInsertRollsBackStatusAndRevisionHistory() = runBlocking {
        val child = child(); credit(child); val id = definition(child)
        val request = UUID.randomUUID(); rewards.request(child, id, request, at.plusSeconds(1)) { }
        val sequence = database.syncDao().identity().sequence
        var checks = 0
        try {
            rewards.approve(child, request, UUID.randomUUID(), at.plusSeconds(2)) {
                if (++checks == 2) throw CancellationException("Backgrounded")
            }
            fail("Canceled parent decision must not commit")
        } catch (_: CancellationException) { }
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertTrue(rewards.wallet(child).decisions.isEmpty())
        assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, rewards.wallet(child).status(request))
    }

    @Test fun childIsolationAndDeletedDefinitionIdentityCannotMoveAcrossFamiliesOrLedgerKinds() = runBlocking {
        val a = child("A"); val b = child("B"); credit(a); credit(b)
        val id = definition(a)
        rejects { rewards.saveDefinition(b, id, ParentRewardDraft(ParentRewardKind.CUSTOM, "Foreign", 1), at.plusSeconds(1)) { } }
        rejects { rewards.request(b, id, UUID.randomUUID(), at.plusSeconds(1)) { } }
        val request = UUID.randomUUID(); rewards.request(a, id, request, at.plusSeconds(1)) { }
        rejects { rewards.approve(b, request, UUID.randomUUID(), at.plusSeconds(2)) { } }
        family.deleteChild(a)
        rejects { rewards.saveDefinition(b, id, ParentRewardDraft(ParentRewardKind.CUSTOM, "Reused", 1), at.plusSeconds(2)) { } }
        rejects { rewards.request(b, definition(b), request, at.plusSeconds(2)) { } }
        assertEquals(1, rewards.wallet(b).totalEarnedStars)
        assertTrue(database.syncDao().revisions().any { it.kind == "REWARD_DEFINITION" && it.recordKey == id.toString() && it.deleted })
        assertTrue(database.syncDao().revisions().any { it.kind == "REWARD_REDEMPTION" && it.recordKey == request.toString() && it.deleted })
    }

    @Test fun nativeChildForeignKeysAndPrimaryKeysRejectOrphansAndChangedImmutableRows() = runBlocking {
        val child = child(); credit(child)
        val grant = rewards.wallet(child).grants.single()
        try { database.parentRewardDao().insertGrant(grant.toRewardEntity()); fail("Duplicate grant PK must fail") }
        catch (_: android.database.sqlite.SQLiteConstraintException) { }
        val foreign = grant.copy(childId = ChildId(UUID.randomUUID())).toRewardEntity()
        try { database.parentRewardDao().insertGrant(foreign); fail("Grant must have its owning child") }
        catch (_: android.database.sqlite.SQLiteConstraintException) { }
        assertEquals(1, database.parentRewardDao().grantCount())
    }

    @Test fun durableDatabaseReopenPreservesDefinitionExactClaimsDecisionsAndUnspentBalance() = runBlocking {
        val name = "parent-reward-restart-${UUID.randomUUID()}.db"
        database.close()
        fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        try {
            database = open(); bind()
            val child = child(); credit(child); val id = definition(child)
            val request = UUID.randomUUID(); rewards.request(child, id, request, at.plusSeconds(1)) { }
            rewards.approve(child, request, UUID.randomUUID(), at.plusSeconds(2)) { }
            val before = rewards.inventory(child); val sequence = database.syncDao().identity().sequence
            database.close(); database = open(); bind()
            val after = rewards.inventory(child)
            assertEquals(before.definitions, after.definitions)
            assertEquals(before.wallet.grants, after.wallet.grants)
            assertEquals(before.wallet.redemptions, after.wallet.redemptions)
            assertEquals(before.wallet.decisions, after.wallet.decisions)
            assertEquals(before.wallet.availableStars, after.wallet.availableStars)
            assertEquals(sequence, database.syncDao().identity().sequence)
            assertEquals(ParentRewardRedemptionStatus.APPROVED, after.wallet.status(request))
        } finally { database.close(); context.deleteDatabase(name) }
    }

    @Test fun malformedClaimEncodingAndNonmillisecondParentActionsAreRejected(): Unit = runBlocking {
        listOf("[]", "[1]", "[\"same\",\"same\"]", "[\"\\u0000\"]").forEach {
            assertThrows(IllegalArgumentException::class.java) { readRewardGrantKeys(it) }
        }
        val child = child()
        rejects { rewards.saveDefinition(child, UUID.randomUUID(),
            ParentRewardDraft(ParentRewardKind.GIFT, "Invalid time", 1), at.plusNanos(1)) { } }
        assertTrue(rewards.inventory(child).definitions.isEmpty())
        val keys = readRewardGrantKeys("[\"owned-key\"]")
        assertThrows(UnsupportedOperationException::class.java) { (keys as MutableSet<*>).clear() }
    }

    private suspend fun child(name: String = "Seed") = family.createChild(name, AgeBand.AGES_7_TO_9).id
    private suspend fun credit(child: String) { family.recordRecall(evidence(child, "credit-$child", at)) }
    private suspend fun definition(child: String): UUID = UUID.randomUUID().also {
        rewards.saveDefinition(child, it, ParentRewardDraft(ParentRewardKind.FAMILY_TIME, "Read together", 1), at) { }
    }
    private fun evidence(child: String, id: String, time: Instant) = RecallEvidence(id,
        ProgressKey(ChildId.parse(child), AyahKey(1, 1)), true, true, true, time)
    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Invalid or stale reward action must fail closed") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}
