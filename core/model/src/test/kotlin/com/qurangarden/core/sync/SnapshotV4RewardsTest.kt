package com.qurangarden.core.sync

import com.qurangarden.core.learning.*
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.*
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SnapshotV4RewardsTest {
    private val family = "00000000-0000-4000-8000-000000000001"
    private val device = "00000000-0000-4000-8000-000000000002"
    private val child = "00000000-0000-4000-8000-000000000003"
    private val sibling = "00000000-0000-4000-8000-000000000004"
    private val definitionId = "00000000-0000-4000-8000-000000000010"
    private val requestId = "00000000-0000-4000-8000-000000000011"
    private val approveId = "00000000-0000-4000-8000-000000000012"
    private val deliverId = "00000000-0000-4000-8000-000000000013"
    private val cancelId = "00000000-0000-4000-8000-000000000014"
    private val secondRequestId = "00000000-0000-4000-8000-000000000015"
    private val catalog = QuranCatalog(listOf(SurahInfo(1, "Secular fixture", "Secular fixture", 7)),
        (1..7).map { QuranVerse(AyahKey(1, it), "Fixture station $it") })
    private fun stamp(time: Long = 100, counter: Long = 2) = SyncStamp(counter, device, time)
    private fun attempt(id: String = "verified", time: Long = 100) = BackupAttempt(id, child, 1, 1,
        true, true, true, time, stamp(time))
    private fun progress(time: Long = 100, count: Int = 1) = BackupProgress(child, 1, 1,
        if (count >= 3) "STABLE" else "MEMORIZED", 100, time, time, count, 0, 0.0,
        time + 86_400_000L, time, 1, stamp(time))
    private fun grant(eventId: String = "verified", count: Int = 1, time: Long = 100) = BackupRewardGrant(
        "$child:credited-recall:$eventId", child, eventId, 1, 1, 1, count, time, stamp(time))
    private fun definition() = BackupRewardDefinition(definitionId, child, "FAMILY_TIME", "Family walk", 1, true, stamp())
    private fun request(id: String = requestId, key: String = grant().grantKey) = BackupRewardRedemption(
        id, child, definitionId, "FAMILY_TIME", "Family walk", 1, listOf(key), 200, stamp(200))
    private fun approval() = BackupRewardDecision(approveId, child, requestId, "APPROVE", 300, null, stamp(300))
    private fun delivery() = BackupRewardDecision(deliverId, child, requestId, "DELIVER", 400, approveId, stamp(400))
    private fun cancellation() = BackupRewardDecision(cancelId, child, requestId, "CANCEL", 400, null, stamp(400))
    private fun snapshot() = FamilySnapshot(schemaVersion = 4, familyId = family, deviceId = device, sequence = 20,
        createdAtMillis = 500, children = listOf(BackupChild(child, "Fixture child", "AGES_7_TO_9", 10, 3, stamp())),
        progress = listOf(progress()), attempts = listOf(attempt()), sessions = emptyList(), unlocks = emptyList(),
        rewardDefinitions = listOf(definition()), rewardGrants = listOf(grant()))
    private fun legacy(version: Int) = snapshot().copy(schemaVersion = version,
        rewardDefinitions = emptyList(), rewardGrants = emptyList(), rewardRedemptions = emptyList(),
        rewardDecisions = emptyList(), gardenCustomizations = emptyList())
    private fun wallet(value: FamilySnapshot) = ParentRewardWallet(ChildId.parse(child),
        value.rewardGrants.filter { it.childId == child }.map { EarnedStarGrant(ChildId.parse(it.childId),
            it.recallEventId, AyahKey(it.surah, it.ayah), it.reviewAlgorithmVersion,
            Instant.ofEpochMilli(it.occurredAtMillis), it.creditedRecallCount) },
        value.rewardRedemptions.filter { it.childId == child }.map { ParentRewardRedemption(UUID.fromString(it.id),
            ChildId.parse(it.childId), UUID.fromString(it.rewardId), ParentRewardKind.valueOf(it.kind),
            it.title, it.costStars, it.grantKeys.toSet(), Instant.ofEpochMilli(it.requestedAtMillis)) },
        value.rewardDecisions.filter { it.childId == child }.map { ParentRewardDecision(UUID.fromString(it.id),
            ChildId.parse(it.childId), UUID.fromString(it.redemptionId), ParentRewardDecisionKind.valueOf(it.kind),
            Instant.ofEpochMilli(it.occurredAtMillis), it.approvalId?.let(UUID::fromString)) })
    private fun refuses(block: () -> Any?) = assertThrows(IllegalArgumentException::class.java) { block() }

    @Test fun appendOnlyKindsAndSchemaFourCarryEveryFieldWithoutIssuingAdditionalStars() {
        assertEquals(listOf(13, 14, 15, 16, 17), listOf(SyncRecordKind.REWARD_DEFINITION,
            SyncRecordKind.REWARD_GRANT, SyncRecordKind.REWARD_REDEMPTION, SyncRecordKind.REWARD_DECISION,
            SyncRecordKind.GARDEN_CUSTOMIZATION).map { it.ordinal })
        val value = snapshot().copy(rewardRedemptions = listOf(request()),
            rewardDecisions = listOf(approval(), delivery()), gardenCustomizations = listOf(BackupGardenCustomization(child, null, stamp())))
        assertEquals(4, value.schemaVersion)
        val restored = FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value))
        assertEquals(value, restored)
        assertEquals(1, wallet(restored).totalEarnedStars); assertEquals(0, wallet(restored).availableStars)
        assertEquals(ParentRewardRedemptionStatus.DELIVERED, wallet(restored).status(UUID.fromString(requestId)))
        assertEquals(value.progress, restored.progress)
        assertEquals(value.rewardGrants, FamilySnapshotMerger.merge(restored, restored).rewardGrants)
    }

    @Test fun capturedPreRewardV3VectorsRetainExactBytesAndDecodeWithAbsentOptionalLists() {
        val expected = mapOf("empty" to "ad352b94dcde861cefbc3748273647f5ac7d102cb68a99e6be99e9f2e1fa8995",
            "representative" to "6f47b5bd00266d570bdc275a3f513279cf197eb9a945903818ef5c94ed3e16c1")
        expected.forEach { (name, sha) ->
            val bytes = Base64.getMimeDecoder().decode(checkNotNull(javaClass.getResourceAsStream(
                "/sync/family-snapshot-v3-$name.base64")).bufferedReader().use { it.readText() })
            assertEquals(sha, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
            val decoded = FamilySnapshotCodec.decode(bytes)
            assertEquals(3, decoded.schemaVersion); assertTrue(decoded.rewardGrants.isEmpty())
            assertTrue(decoded.gardenCustomizations.isEmpty()); assertArrayEquals(bytes, FamilySnapshotCodec.encode(decoded))
        }
    }

    @Test fun earlierVersionsCannotCarryAnyRewardArrayOrNewDeletionKind() {
        listOf(1, 2, 3).forEach { version ->
            val old = legacy(version)
            refuses { snapshot().copy(schemaVersion = version).validate() }
            refuses { old.copy(rewardDefinitions = listOf(definition())).validate() }
            refuses { old.copy(rewardRedemptions = listOf(request())).validate() }
            refuses { old.copy(rewardDecisions = listOf(approval())).validate() }
            refuses { old.copy(gardenCustomizations = listOf(BackupGardenCustomization(child, null, stamp()))).validate() }
            SyncRecordKind.entries.filter { it.ordinal >= 13 }.forEach { kind ->
                val key = when (kind) { SyncRecordKind.REWARD_GRANT -> grant().grantKey
                    SyncRecordKind.GARDEN_CUSTOMIZATION -> child; else -> definitionId }
                refuses { old.copy(tombstones = listOf(SyncTombstone(kind, child, key, stamp()))).validate() }
            }
        }
    }

    @Test fun olderImportPreservesLocalLedgersAndRepeatedUnionRemainsIdempotent() {
        val value = snapshot().copy(rewardRedemptions = listOf(request()), rewardDecisions = listOf(approval()),
            gardenCustomizations = listOf(BackupGardenCustomization(child, null, stamp())))
        listOf(1, 2, 3).forEach { version ->
            assertEquals(value, FamilySnapshotMerger.merge(value, legacy(version)))
            assertEquals(value.rewardGrants, FamilySnapshotMerger.merge(legacy(version), value).rewardGrants)
        }
        assertEquals(value, FamilySnapshotMerger.merge(value, value))
    }

    @Test fun grantRequiresExactVerifiedOwnedRecallReferenceTimeAlgorithmAndCreditedOrdinal() {
        val bad = listOf(grant().copy(recallEventId = "missing"), grant().copy(grantKey = "$child:fake:verified"),
            grant().copy(childId = sibling), grant().copy(surah = 2), grant().copy(ayah = 2),
            grant().copy(occurredAtMillis = 101), grant().copy(reviewAlgorithmVersion = 2),
            grant().copy(creditedRecallCount = 0), grant().copy(creditedRecallCount = 2),
            grant().copy(stamp = stamp(99)))
        bad.forEach { record -> refuses { snapshot().copy(rewardGrants = listOf(record)).validate() } }
        listOf(attempt().copy(recalledWithoutText = false), attempt().copy(connectedRecall = false),
            attempt().copy(parentConfirmed = false)).forEach { evidence ->
            refuses { snapshot().copy(attempts = listOf(evidence)).validate() }
        }
        refuses { snapshot().copy(progress = emptyList()).validate() }
    }

    @Test fun historicalAcceptedRecallIsNotRetroactivelyRejectedByChildCreationTime() {
        val value = snapshot().copy(children = snapshot().children.map { it.copy(createdAtMillis = 90) })
            .copy(progress = listOf(progress(100)), attempts = listOf(attempt(time = 100)))
        value.validate()
        val older = value.copy(children = value.children.map { it.copy(createdAtMillis = 100) },
            attempts = listOf(attempt(time = 90)), progress = listOf(progress(90).copy(firstLearnedAtMillis = 90)),
            rewardGrants = listOf(grant(time = 90)))
        older.validate()
    }

    @Test fun duplicateAndMissingLedgerKeysAreRefusedBeforeRestore() {
        val value = snapshot()
        refuses { value.copy(rewardDefinitions = listOf(definition(), definition())).validate() }
        refuses { value.copy(rewardGrants = listOf(grant(), grant())).validate() }
        refuses { value.copy(rewardRedemptions = listOf(request(), request())).validate() }
        refuses { value.copy(rewardRedemptions = listOf(request()), rewardDecisions = listOf(approval(), approval())).validate() }
        refuses { value.copy(rewardRedemptions = listOf(request(key = "$child:credited-recall:missing"))).validate() }
        refuses { value.copy(rewardRedemptions = listOf(request().copy(costStars = 2,
            grantKeys = listOf(grant().grantKey, grant().grantKey)))).validate() }
    }

    @Test fun titlesCostIdentityAndRevisionBoundsFailClosed() {
        listOf(definition().copy(title = " "), definition().copy(title = "x".repeat(81)),
            definition().copy(title = "control\n"), definition().copy(title = "bad\uD800"),
            definition().copy(title = " space "), definition().copy(costStars = 0),
            definition().copy(costStars = ParentRewards.MAX_REWARD_COST + 1),
            definition().copy(id = "not-a-uuid"), definition().copy(stamp = stamp(9)),
            definition().copy(stamp = stamp(100, 21))).forEach {
            refuses { snapshot().copy(rewardDefinitions = listOf(it)).validate() }
        }
        val changed = snapshot().copy(rewardGrants = listOf(grant().copy(stamp = stamp(100, 21))))
        refuses { changed.validate() }
    }

    @Test fun parentDecisionsNeedOwnedRequestChronologyAndExplicitApprovalBeforeDelivery() {
        val value = snapshot().copy(rewardRedemptions = listOf(request()))
        refuses { value.copy(rewardDecisions = listOf(delivery())).validate() }
        refuses { value.copy(rewardDecisions = listOf(approval().copy(occurredAtMillis = 199))).validate() }
        refuses { value.copy(rewardDecisions = listOf(approval(), delivery().copy(approvalId = deliverId))).validate() }
        refuses { value.copy(rewardDecisions = listOf(approval(), delivery().copy(occurredAtMillis = 299))).validate() }
        refuses { value.copy(rewardDecisions = listOf(approval().copy(approvalId = approveId))).validate() }
        refuses { value.copy(rewardDecisions = listOf(approval().copy(childId = sibling))).validate() }
        refuses { value.copy(rewardRedemptions = listOf(request().copy(requestedAtMillis = 99))).validate() }
    }

    @Test fun immutablePayloadChangesAbortMergeWhileSameEvidenceCanKeepNewerRevision() {
        val value = snapshot().copy(rewardRedemptions = listOf(request()), rewardDecisions = listOf(approval()))
        val newer = stamp(500, 10)
        assertEquals(newer, FamilySnapshotMerger.merge(value,
            value.copy(rewardGrants = listOf(grant().copy(stamp = newer)))).rewardGrants.single().stamp)
        refuses { FamilySnapshotMerger.merge(value, value.copy(rewardRedemptions = listOf(request().copy(title = "Changed", stamp = newer)))) }
        refuses { FamilySnapshotMerger.merge(value, value.copy(rewardDecisions = listOf(approval().copy(occurredAtMillis = 301, stamp = newer)))) }
        val changedGrant = value.copy(progress = listOf(progress(count = 2)),
            attempts = listOf(attempt(), attempt("second-credit")),
            rewardGrants = listOf(grant().copy(creditedRecallCount = 2, stamp = newer)))
        changedGrant.validate()
        refuses { FamilySnapshotMerger.merge(value, changedGrant) }
    }

    @Test fun definitionEditKeepsHistoricalRequestSnapshotAndEqualTimePayloadConflictRefuses() {
        val value = snapshot().copy(rewardRedemptions = listOf(request()))
        val edited = value.copy(rewardDefinitions = listOf(definition().copy(kind = "CUSTOM", title = "New title",
            costStars = 2, active = false, stamp = stamp(500, 9))))
        val merged = FamilySnapshotMerger.merge(value, edited)
        assertEquals(edited.rewardDefinitions, merged.rewardDefinitions); assertEquals(value.rewardRedemptions, merged.rewardRedemptions)
        refuses { FamilySnapshotMerger.merge(value, value.copy(rewardDefinitions = listOf(definition().copy(
            title = "Concurrent changed title", stamp = stamp(100, 3))))) }
        val erased = value.copy(rewardDefinitions = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.REWARD_DEFINITION, child, definitionId, stamp(400, 8))))
        assertTrue(FamilySnapshotMerger.merge(value, erased).rewardDefinitions.isEmpty())
        assertTrue(FamilySnapshotMerger.merge(erased, edited).rewardDefinitions.isEmpty())
        refuses { edited.copy(tombstones = erased.tombstones).validate() }
    }

    @Test fun rewardUUIDCannotChangeOwnerOrKindIncludingDefinitionReferenceAndDeletedHistory() {
        val value = snapshot().copy(rewardRedemptions = listOf(request()))
        refuses { value.copy(rewardRedemptions = listOf(request().copy(id = definitionId))).validate() }
        refuses { value.copy(rewardDecisions = listOf(approval().copy(id = requestId))).validate() }
        val deleted = legacy(3).copy(schemaVersion = 4, tombstones = listOf(
            SyncTombstone(SyncRecordKind.REWARD_DECISION, child, definitionId, stamp(500, 10))))
        refuses { FamilySnapshotMerger.merge(value, deleted) }
        val twoChildren = value.copy(children = value.children + listOf(BackupChild(sibling, "Sibling", "AGES_4_TO_6", 10, 2, stamp())))
        refuses { twoChildren.copy(rewardDefinitions = listOf(definition().copy(childId = sibling))).validate() }
        val definitionErased = value.copy(rewardDefinitions = emptyList())
        refuses { FamilySnapshotMerger.merge(definitionErased, twoChildren.copy(rewardRedemptions = emptyList(),
            rewardDefinitions = listOf(definition().copy(childId = sibling)))) }
    }

    @Test fun aliasesForOneActualCreditSlotCountOneStarAndCannotBeSpentTwiceWithinOneClaim() {
        val alias = grant("offline-alias")
        val value = snapshot().copy(attempts = listOf(attempt(), attempt("offline-alias")), rewardGrants = listOf(grant(), alias))
        value.validate(); assertEquals(1, wallet(value).totalEarnedStars)
        val claimed = value.copy(rewardRedemptions = listOf(request(key = alias.grantKey)))
        assertEquals(0, wallet(claimed.validate()).availableStars)
        refuses { value.copy(rewardRedemptions = listOf(request().copy(costStars = 2,
            grantKeys = listOf(grant().grantKey, alias.grantKey)))).validate() }
    }

    @Test fun concurrentClaimsRemainHeldWithoutNegativeBalanceOrAutomaticFulfillment() {
        val a = snapshot().copy(rewardRedemptions = listOf(request()))
        val b = snapshot().copy(rewardRedemptions = listOf(request(secondRequestId)))
        val merged = FamilySnapshotMerger.merge(a, b)
        val wallet = wallet(merged)
        assertEquals(1, wallet.totalEarnedStars); assertEquals(0, wallet.availableStars)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, wallet.status(UUID.fromString(requestId)))
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, wallet.status(UUID.fromString(secondRequestId)))
        assertTrue(merged.rewardDecisions.isEmpty())
        assertEquals(merged, FamilySnapshotMerger.merge(merged, b))
    }

    @Test fun laterOfflineFailureRetainsEarlierActualCreditWithoutClearingCareOrDuplicatingStars() {
        val branches = offlineCreditAndLaterFailure()
        val credited = branches.first.validateCanonicalAyahs(catalog)
        val failed = branches.second.validateCanonicalAyahs(catalog)
        assertEquals(2, credited.progress.single().successfulRecallCount)
        assertEquals(1, failed.progress.single().successfulRecallCount)
        val merged = FamilySnapshotMerger.merge(credited, failed).validateCanonicalAyahs(catalog)
        val care = merged.progress.single()
        assertEquals("NEEDS_REVIEW", care.status)
        assertEquals(2, care.successfulRecallCount)
        assertEquals(failed.progress.single().recentFailureCount, care.recentFailureCount)
        assertEquals(failed.progress.single().difficultyScore, care.difficultyScore, 0.0)
        assertEquals(failed.progress.single().nextReviewAtMillis, care.nextReviewAtMillis)
        assertEquals(failed.progress.single().stamp, care.stamp)
        assertEquals(100L, care.firstLearnedAtMillis)
        assertEquals(200L, care.lastRecallAtMillis)
        assertEquals(300L, care.lastReviewedAtMillis)
        assertEquals(2, wallet(merged).totalEarnedStars)
        assertEquals(2, wallet(merged).availableStars)
        assertEquals(merged, FamilySnapshotMerger.merge(merged, failed))
        assertEquals(merged, FamilySnapshotMerger.merge(merged, credited))
        assertEquals(merged.progress, FamilySnapshotMerger.merge(failed, credited).progress)
        assertEquals(merged.rewardGrants, FamilySnapshotMerger.merge(failed, credited).rewardGrants)

        // The next actual due review starts from retained history, rather than reusing ordinal 2.
        val actual = ReviewEngine.apply(care.toDomainProgress(), RecallEvidence("post-merge-credit",
            ProgressKey(ChildId.parse(child), AyahKey(1, 1)), true, true, true, Instant.ofEpochMilli(400)))
        assertTrue(actual.creditedRecall)
        assertEquals(3, actual.progress.successfulRecallCount)
        val withNextCredit = ParentRewards.credit(wallet(merged), actual)
        assertEquals(3, withNextCredit.totalEarnedStars)
        assertEquals(3, ParentRewards.credit(withNextCredit, actual).totalEarnedStars)
    }

    @Test fun olderClientFailureCannotEraseAnActualFirstCreditOrItsCurrentCareAssessment() {
        val prior = AyahProgress(ChildId.parse(child), AyahKey(1, 1), MemorizationStatus.NEW,
            null, null, null, 0, 0, 0.0, null, Instant.ofEpochMilli(100))
        val credit = ReviewEngine.apply(prior, RecallEvidence("first-credit", prior.key,
            true, true, true, Instant.ofEpochMilli(200)))
        val failure = ReviewEngine.apply(prior, RecallEvidence("older-client-failure", prior.key,
            false, false, false, Instant.ofEpochMilli(300)))
        val actualGrant = requireNotNull(ParentRewards.grantFor(credit))
        val credited = snapshot().copy(progress = listOf(credit.progress.toBackupProgress()),
            attempts = listOf(attempt("first-credit", 200)), rewardGrants = listOf(actualGrant.toBackupGrant()))
        val failed = legacy(3).copy(progress = listOf(failure.progress.toBackupProgress()),
            attempts = listOf(attempt("older-client-failure", 300).copy(
                recalledWithoutText = false, connectedRecall = false, parentConfirmed = false)))
        credited.validateCanonicalAyahs(catalog); failed.validateCanonicalAyahs(catalog)
        val merged = FamilySnapshotMerger.merge(credited, failed).validateCanonicalAyahs(catalog)
        assertEquals("NEEDS_REVIEW", merged.progress.single().status)
        assertEquals(1, merged.progress.single().successfulRecallCount)
        assertEquals(200L, merged.progress.single().firstLearnedAtMillis)
        assertEquals(200L, merged.progress.single().lastRecallAtMillis)
        assertEquals(300L, merged.progress.single().nextReviewAtMillis)
        assertEquals(1, wallet(merged).totalEarnedStars)
        assertEquals(merged, FamilySnapshotMerger.merge(merged, failed))
    }

    @Test fun earnedHistoryReconciliationStillRejectsChangedCareUnderTheSameRevision() {
        val (credited, failed) = offlineCreditAndLaterFailure()
        val firstFailure = failed.progress.single().toDomainProgress()
        val extraFailure = ReviewEngine.apply(firstFailure, RecallEvidence("contradictory-care", firstFailure.key,
            false, false, false, firstFailure.updatedAt))
        val contradictory = failed.copy(progress = listOf(extraFailure.progress.toBackupProgress()),
            attempts = failed.attempts + attempt("contradictory-care", 300).copy(
                recalledWithoutText = false, connectedRecall = false, parentConfirmed = false))
        contradictory.validateCanonicalAyahs(catalog)
        val merged = FamilySnapshotMerger.merge(credited, failed)
        refuses { FamilySnapshotMerger.merge(merged, contradictory) }
    }

    private fun offlineCreditAndLaterFailure(): Pair<FamilySnapshot, FamilySnapshot> {
        val fresh = AyahProgress(ChildId.parse(child), AyahKey(1, 1), MemorizationStatus.NEW,
            null, null, null, 0, 0, 0.0, null, Instant.ofEpochMilli(10))
        val prior = ReviewEngine.apply(fresh, RecallEvidence("verified", fresh.key,
            true, true, true, Instant.ofEpochMilli(100))).progress
        val credit = ReviewEngine.apply(prior, RecallEvidence("offline-credit", prior.key,
            true, true, true, Instant.ofEpochMilli(200)))
        val failure = ReviewEngine.apply(prior, RecallEvidence("offline-failure", prior.key,
            false, false, false, Instant.ofEpochMilli(300)))
        val credited = snapshot().copy(progress = listOf(credit.progress.toBackupProgress()),
            attempts = listOf(attempt(), attempt("offline-credit", 200)),
            rewardGrants = listOf(grant(), requireNotNull(ParentRewards.grantFor(credit)).toBackupGrant()))
        val failed = snapshot().copy(progress = listOf(failure.progress.toBackupProgress()),
            attempts = listOf(attempt(), attempt("offline-failure", 300).copy(
                recalledWithoutText = false, connectedRecall = false, parentConfirmed = false)))
        return credited to failed
    }

    private fun BackupProgress.toDomainProgress() = AyahProgress(ChildId.parse(childId), AyahKey(surah, ayah),
        MemorizationStatus.valueOf(status), firstLearnedAtMillis?.let(Instant::ofEpochMilli),
        lastRecallAtMillis?.let(Instant::ofEpochMilli), lastReviewedAtMillis?.let(Instant::ofEpochMilli),
        successfulRecallCount, recentFailureCount, difficultyScore, nextReviewAtMillis?.let(Instant::ofEpochMilli),
        Instant.ofEpochMilli(updatedAtMillis))

    private fun AyahProgress.toBackupProgress() = BackupProgress(childId.toString(), ayah.surah, ayah.ayah,
        status.name, firstLearnedAt?.toEpochMilli(), lastRecallAt?.toEpochMilli(), lastReviewedAt?.toEpochMilli(),
        successfulRecallCount, recentFailureCount, difficultyScore, nextReviewAt?.toEpochMilli(),
        updatedAt.toEpochMilli(), ReviewEngine.ALGORITHM_VERSION, stamp(updatedAt.toEpochMilli()))

    private fun EarnedStarGrant.toBackupGrant() = BackupRewardGrant(key, childId.toString(), recallEventId,
        ayah.surah, ayah.ayah, reviewAlgorithmVersion, creditedRecallCount, occurredAt.toEpochMilli(),
        stamp(occurredAt.toEpochMilli()))

    @Test fun concurrentDeliveryAndCancellationKeepSpentSlotHeldForParentReview() {
        val a = snapshot().copy(rewardRedemptions = listOf(request()), rewardDecisions = listOf(approval(), delivery()))
        val b = snapshot().copy(rewardRedemptions = listOf(request()), rewardDecisions = listOf(cancellation()))
        val merged = FamilySnapshotMerger.merge(a, b)
        assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, wallet(merged).status(UUID.fromString(requestId)))
        assertEquals(0, wallet(merged).availableStars)
        assertEquals(3, merged.rewardDecisions.size)
    }

    @Test fun permanentChildDeletionDerivesEveryRewardIdentityFromAnOlderClient() {
        val value = snapshot().copy(rewardRedemptions = listOf(request()), rewardDecisions = listOf(approval()),
            gardenCustomizations = listOf(BackupGardenCustomization(child, null, stamp())))
        val deleted = legacy(1).copy(children = emptyList(), progress = emptyList(), attempts = emptyList(),
            tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD, child, child, stamp(600, 10))))
        val merged = FamilySnapshotMerger.merge(value, deleted)
        assertTrue(merged.children.isEmpty()); assertTrue(merged.rewardDefinitions.isEmpty()); assertTrue(merged.rewardGrants.isEmpty())
        assertTrue(merged.rewardRedemptions.isEmpty()); assertTrue(merged.rewardDecisions.isEmpty()); assertTrue(merged.gardenCustomizations.isEmpty())
        listOf(SyncRecordKind.REWARD_DEFINITION to definitionId, SyncRecordKind.REWARD_GRANT to grant().grantKey,
            SyncRecordKind.REWARD_REDEMPTION to requestId, SyncRecordKind.REWARD_DECISION to approveId,
            SyncRecordKind.GARDEN_CUSTOMIZATION to child).forEach { (kind, id) ->
            assertTrue(merged.tombstones.any { it.kind == kind && it.recordKey == id && it.childId == child })
        }
        assertEquals(merged, FamilySnapshotMerger.merge(merged, value))
        val siblingOnly = legacy(3).copy(schemaVersion = 4, children = listOf(BackupChild(sibling, "Sibling", "AGES_4_TO_6", 10, 2, stamp())),
            progress = emptyList(), attempts = emptyList(), rewardDefinitions = listOf(definition().copy(childId = sibling)))
        refuses { FamilySnapshotMerger.merge(merged, siblingOnly) }
    }

    @Test fun immutableTombstonesPreventNewerReimportAndNeverFreeUUIDKindReservation() {
        val value = snapshot().copy(rewardRedemptions = listOf(request()), rewardDecisions = listOf(approval()))
        val deleted = value.copy(rewardDecisions = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.REWARD_DECISION, child, approveId, stamp(400, 8))))
        val future = value.copy(rewardDecisions = listOf(approval().copy(stamp = stamp(500, 12))))
        assertTrue(FamilySnapshotMerger.merge(deleted, future).rewardDecisions.isEmpty())
        refuses { future.copy(tombstones = deleted.tombstones).validate() }
        refuses { FamilySnapshotMerger.merge(deleted, snapshot().copy(rewardDefinitions = listOf(definition().copy(id = approveId)))) }
        val grantDeleted = snapshot().copy(rewardGrants = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.REWARD_GRANT, child, grant().grantKey, stamp(400, 8))))
        assertTrue(FamilySnapshotMerger.merge(grantDeleted, snapshot()).rewardGrants.isEmpty())
    }

    @Test fun deletingDefinitionPayloadStillReservesReferencedUUIDAfterChildDeletion() {
        val value = snapshot().copy(rewardDefinitions = emptyList(), rewardRedemptions = listOf(request()))
        val deleted = legacy(1).copy(children = emptyList(), progress = emptyList(), attempts = emptyList(),
            tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD, child, child, stamp(600, 10))))
        val merged = FamilySnapshotMerger.merge(value, deleted)
        assertTrue(merged.tombstones.any { it.kind == SyncRecordKind.REWARD_DEFINITION && it.recordKey == definitionId })
    }

    @Test fun customizationNeedsEarnedOwningRuleAndExplicitNullClearsWithoutDeletingInventory() {
        val third = 86_400_100L
        val value = snapshot().copy(attempts = listOf(attempt("first"), attempt("second"), attempt("third", third)),
            progress = listOf(progress(third, 3)), rewardGrants = listOf(grant("first")),
            unlocks = listOf(BackupUnlock(child, "verified-ayahs-1", "third", stamp(third))),
            gardenCustomizations = listOf(BackupGardenCustomization(child, "verified-ayahs-1", stamp(third))))
        value.validateCanonicalAyahs(catalog)
        refuses { value.copy(gardenCustomizations = listOf(BackupGardenCustomization(child, "verified-ayahs-3", stamp(third)))).validate() }
        refuses { value.copy(gardenCustomizations = listOf(BackupGardenCustomization(child, "unknown", stamp(third)))).validate() }
        refuses { value.copy(gardenCustomizations = listOf(BackupGardenCustomization(sibling, "verified-ayahs-1", stamp(third)))).validate() }
        val cleared = value.copy(gardenCustomizations = listOf(BackupGardenCustomization(child, null, stamp(third + 1, 8))))
        val merged = FamilySnapshotMerger.merge(value, cleared)
        assertNull(merged.gardenCustomizations.single().selectedRuleId); assertEquals(value.unlocks, merged.unlocks)
        assertEquals(cleared.gardenCustomizations, FamilySnapshotMerger.merge(legacy(3), cleared).gardenCustomizations)
    }

    @Test fun malformedRewardTombstoneKeysCannotReserveAnotherChildGrantOrInvalidUUID() {
        listOf(SyncTombstone(SyncRecordKind.REWARD_GRANT, child, "$sibling:credited-recall:verified", stamp()),
            SyncTombstone(SyncRecordKind.REWARD_GRANT, child, "$child:credited-recall:", stamp()),
            SyncTombstone(SyncRecordKind.REWARD_DEFINITION, child, "not-a-uuid", stamp()),
            SyncTombstone(SyncRecordKind.GARDEN_CUSTOMIZATION, child, sibling, stamp())).forEach {
            refuses { snapshot().copy(tombstones = listOf(it)).validate() }
        }
    }

    @Test fun maximumSupportedEventKeySurvivesGrantTransportAndPermanentDeletion() {
        val eventId = "x".repeat(128)
        val value = snapshot().copy(attempts = listOf(attempt(eventId)), rewardGrants = listOf(grant(eventId)))
        assertTrue(value.rewardGrants.single().grantKey.length > 180)
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        val deleted = value.copy(rewardGrants = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.REWARD_GRANT, child, grant(eventId).grantKey, stamp(400, 8))))
        assertTrue(FamilySnapshotMerger.merge(value, deleted).rewardGrants.isEmpty())
        assertEquals(deleted, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(deleted)))
    }

    @Test fun fullyConsistentGrantStillNeedsPublisherCanonicalAyahBeforeRestore() {
        val value = snapshot().copy(progress = listOf(progress().copy(ayah = 8)),
            attempts = listOf(attempt().copy(ayah = 8)), rewardGrants = listOf(grant().copy(ayah = 8)))
        value.validate()
        refuses { value.validateCanonicalAyahs(catalog) }
    }

    @Test fun boundedWireCountsUnknownEnumDowngradeAndTrailingDataFailClosed() {
        val value = snapshot()
        val bytes = FamilySnapshotCodec.encode(value)
        refuses { FamilySnapshotCodec.decode(bytes + byteArrayOf(0)) }
        refuses { FamilySnapshotCodec.decode(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(it.size - 4, Int.MAX_VALUE) }) }
        refuses { FamilySnapshotCodec.decode(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(4, 3) }) }
        refuses { value.copy(rewardDefinitions = listOf(definition().copy(kind = "MONEY"))).validate() }
        refuses { value.copy(rewardRedemptions = listOf(request()), rewardDecisions = listOf(approval().copy(kind = "AUTO_DELIVER"))).validate() }
    }
}
