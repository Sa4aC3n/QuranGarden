package com.qurangarden.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.*
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.*
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.*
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

/** Native SQL tracking and encrypted import, rather than a second in-memory wallet implementation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RoomParentRewardSyncTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var family: QuranGardenRepository
    private lateinit var rewards: ParentRewardRepository
    private lateinit var decorations: GardenCustomizationRepository
    private lateinit var catalog: QuranCatalog
    private lateinit var store: RoomFamilySyncStore
    private var authorized = true
    private val at = Instant.parse("2030-01-01T09:00:00Z")

    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase()
        family = QuranGardenRepository(database)
        rewards = ParentRewardRepository(database)
        decorations = GardenCustomizationRepository(database)
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        store = RoomFamilySyncStore(database, catalog) { authorized }
    }
    @After fun close() { database.close() }
    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()

    @Test fun encryptedFullAdoptionPreservesActualCreditsRequestsExplicitDeliveryAndEarnedDecoration() = runBlocking {
        val fixture = fullFamily()
        val before = store.snapshot()
        assertEquals(FamilySnapshot.CURRENT_SCHEMA_VERSION, before.schemaVersion)
        assertEquals(3, before.rewardGrants.size)
        assertEquals(1, before.rewardRedemptions.size)
        assertEquals(2, before.rewardDecisions.size)
        assertEquals(1, before.gardenCustomizations.size)
        assertEquals(1, before.passageAttempts.size)
        assertEquals(3, before.progress.single().successfulRecallCount)
        val password = "Separate family backup phrase 2030".toCharArray()
        val encrypted = EncryptedFamilyBackup.encrypt(before, password)
        val restored = EncryptedFamilyBackup.decrypt(encrypted, password)
        password.fill('\u0000')
        val destination = newDatabase()
        try {
            val destinationStore = RoomFamilySyncStore(destination, catalog) { true }
            destinationStore.restore(restored, approvedForeignImport = true, adoptForeignFamily = true)
            val exported = destinationStore.snapshot()
            assertEquals(before.familyId, exported.familyId)
            assertNotEquals(before.deviceId, exported.deviceId)
            assertEquals(before.progress, exported.progress)
            assertEquals(before.attempts, exported.attempts)
            assertEquals(before.rewardGrants, exported.rewardGrants)
            assertEquals(before.rewardDefinitions, exported.rewardDefinitions)
            assertEquals(before.rewardRedemptions, exported.rewardRedemptions)
            assertEquals(before.rewardDecisions.associateBy { it.id }, exported.rewardDecisions.associateBy { it.id })
            assertEquals(before.gardenCustomizations, exported.gardenCustomizations)
            assertEquals(before.passageAttempts, exported.passageAttempts)
            val wallet = ParentRewardRepository(destination).wallet(fixture.child)
            assertEquals(3, wallet.totalEarnedStars)
            assertEquals(2, wallet.availableStars)
            assertEquals(ParentRewardRedemptionStatus.DELIVERED, wallet.status(fixture.request))
            assertEquals(fixture.approval, wallet.decisions.single { it.id == fixture.delivery }.approvalId)
            assertEquals("verified-ayahs-1", GardenCustomizationRepository(destination).customization(fixture.child))
        } finally { destination.close() }
    }

    @Test fun replayingRestorationAndActualRecallCallbackNeverIssuesOrSpendsAnotherStar() = runBlocking {
        val fixture = fullFamily()
        val original = store.snapshot()
        val before = durableState(database)
        repeat(3) {
            store.restore(FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(original)))
            assertFalse(family.recordRecall(creditEvidence(fixture.child, 0)).applied)
            rewards.request(fixture.child, fixture.reward, fixture.request, at.plusSeconds(86_405)) { }
            rewards.approve(fixture.child, fixture.request, fixture.approval, at.plusSeconds(86_406)) { }
            rewards.deliver(fixture.child, fixture.request, fixture.delivery, at.plusSeconds(86_407)) { }
        }
        assertEquals(before, durableState(database))
        assertEquals(3, rewards.wallet(fixture.child).grants.size)
        assertEquals(2, rewards.wallet(fixture.child).availableStars)
        assertEquals(3, family.getProgress(fixture.child).single().successfulRecallCount)
    }

    @Test fun versionsOneTwoAndThreeRetainNewLocalRewardsAndNeverBackfillOnAFormerClientImport() = runBlocking {
        val fixture = fullFamily()
        val source = store.snapshot()
        val before = durableState(database)
        for (version in 1..3) {
            val old = FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(legacy(source, version)))
            assertTrue(old.rewardGrants.isEmpty())
            store.restore(old)
            assertEquals(before, durableState(database))
            val destination = newDatabase()
            try {
                val destinationStore = RoomFamilySyncStore(destination, catalog) { true }
                destinationStore.restore(old, approvedForeignImport = true, adoptForeignFamily = true)
                val destinationFamily = QuranGardenRepository(destination)
                val destinationRewards = ParentRewardRepository(destination)
                assertEquals(3, destinationFamily.getProgress(fixture.child).single().successfulRecallCount)
                assertEquals(3, destination.dao().countAttempts(fixture.child))
                assertTrue(destinationRewards.wallet(fixture.child).grants.isEmpty())
                assertTrue(destinationRewards.inventory(fixture.child).definitions.isEmpty())
                assertNull(GardenCustomizationRepository(destination).customization(fixture.child))
                assertTrue(destination.gardenCustomizationDao().selection(fixture.child) == null)
                assertEquals(if (version >= 3) 1 else 0, destination.passageRecallDao().list(fixture.child).size)
                destinationFamily.recordRecall(RecallEvidence("new-after-v$version",
                    ProgressKey(ChildId.parse(fixture.child), AyahKey(1, 1)), true, true, true,
                    at.plusSeconds(5 * 86_400)))
                val wallet = destinationRewards.wallet(fixture.child)
                assertEquals(1, wallet.totalEarnedStars)
                assertEquals(4, wallet.grants.single().creditedRecallCount)
                assertEquals("new-after-v$version", wallet.grants.single().recallEventId)
            } finally { destination.close() }
        }
    }

    @Test fun explicitCustomizationClearSurvivesOldBackupsAndASecondDeviceWithoutChangingLearning() = runBlocking {
        val fixture = fullFamily()
        val old = store.snapshot()
        val learning = old.progress
        decorations.selectCustomization(fixture.child, null, at.plusSeconds(86_410)) { }
        val cleared = store.snapshot()
        assertNull(cleared.gardenCustomizations.single().selectedRuleId)
        assertFalse(database.syncDao().revisions().single { it.kind == "GARDEN_CUSTOMIZATION" }.deleted)
        store.restore(old)
        store.restore(legacy(old, 3))
        assertNull(decorations.customization(fixture.child))
        assertEquals(learning, store.snapshot().progress)
        assertEquals(3, rewards.wallet(fixture.child).totalEarnedStars)
        val destination = newDatabase()
        try {
            val destinationStore = RoomFamilySyncStore(destination, catalog) { true }
            destinationStore.restore(store.snapshot(), approvedForeignImport = true, adoptForeignFamily = true)
            assertNotNull(destination.gardenCustomizationDao().selection(fixture.child))
            assertNull(GardenCustomizationRepository(destination).customization(fixture.child))
            assertEquals(3, ParentRewardRepository(destination).wallet(fixture.child).totalEarnedStars)
        } finally { destination.close() }
    }

    @Test fun childCascadeReservesEveryRewardIdentityAndOldBackupCannotResurrectThemOrTouchSibling() = runBlocking {
        val fixture = fullFamily()
        val sibling = family.createChild("Sibling", AgeBand.AGES_4_TO_6).id
        val old = store.snapshot()
        family.deleteChild(fixture.child)
        store.restore(old)
        val after = store.snapshot()
        assertEquals(listOf(sibling), after.children.map { it.id })
        assertTrue(after.rewardDefinitions.isEmpty() && after.rewardGrants.isEmpty() &&
            after.rewardRedemptions.isEmpty() && after.rewardDecisions.isEmpty() && after.gardenCustomizations.isEmpty())
        val reservations = after.tombstones.map { it.kind to it.recordKey }.toSet()
        assertTrue(reservations.containsAll(rewardReservations(old)))
        rejects { rewards.saveDefinition(sibling, fixture.reward,
            ParentRewardDraft(ParentRewardKind.CUSTOM, "Reused deleted option", 1), at.plusSeconds(90_000)) { } }
        rejects { rewards.saveDefinition(sibling, fixture.request,
            ParentRewardDraft(ParentRewardKind.CUSTOM, "Reused request as option", 1), at.plusSeconds(90_000)) { } }
        rejects { rewards.saveDefinition(sibling, fixture.approval,
            ParentRewardDraft(ParentRewardKind.CUSTOM, "Reused decision as option", 1), at.plusSeconds(90_000)) { } }
        assertEquals(0, rewards.wallet(sibling).totalEarnedStars)
    }

    @Test fun legacyChildOnlyDeletionDerivesNewLedgerTombstonesBeforeSuppressedSqlCascade() = runBlocking {
        val fixture = fullFamily()
        val old = store.snapshot()
        val deletion = SyncTombstone(SyncRecordKind.CHILD, fixture.child, fixture.child,
            SyncStamp(old.sequence + 100, UUID.randomUUID().toString(), at.plusSeconds(90_000).toEpochMilli()))
        val oldDeviceDeletion = legacy(old, 3).copy(sequence = old.sequence + 100,
            children = emptyList(), progress = emptyList(), attempts = emptyList(), sessions = emptyList(),
            unlocks = emptyList(), journeys = emptyList(), journeyItems = emptyList(), habits = emptyList(),
            companions = emptyList(), childSettings = emptyList(), memorizationPlans = emptyList(),
            passageAttempts = emptyList(), exerciseAttempts = emptyList(), tombstones = listOf(deletion))
        store.restore(FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(oldDeviceDeletion)))
        val exported = store.snapshot()
        assertTrue(exported.children.isEmpty())
        assertTrue(exported.rewardGrants.isEmpty() && exported.rewardRedemptions.isEmpty() &&
            exported.rewardDecisions.isEmpty() && exported.rewardDefinitions.isEmpty() && exported.gardenCustomizations.isEmpty())
        assertTrue(exported.tombstones.map { it.kind to it.recordKey }.toSet().containsAll(rewardReservations(old)))
        assertTrue(exported.tombstones.any { it.kind == SyncRecordKind.PASSAGE_ATTEMPT && it.recordKey == old.passageAttempts.single().eventId })
        store.restore(old)
        assertTrue(family.listChildren().isEmpty())
        val sibling = family.createChild("New sibling", AgeBand.AGES_7_TO_9).id
        rejects { rewards.saveDefinition(sibling, fixture.request,
            ParentRewardDraft(ParentRewardKind.CUSTOM, "Reused erased request", 1), at.plusSeconds(90_001)) { } }
        assertFalse(database.syncDao().identity().suppressTracking)
    }

    @Test fun liveRewardUuidCannotChangeChildOrLedgerKindEvenWhenIncomingSnapshotIsValidByItself() = runBlocking {
        val fixture = fullFamily()
        val sibling = family.createChild("Sibling", AgeBand.AGES_7_TO_9).id
        val source = store.snapshot()
        val before = durableState(database)
        val foreignOption = source.rewardDefinitions.first().copy(childId = sibling,
            stamp = SyncStamp(source.sequence + 100, source.deviceId, at.plusSeconds(90_000).toEpochMilli()))
        val incoming = source.copy(sequence = source.sequence + 100, rewardDefinitions = listOf(foreignOption),
            rewardGrants = emptyList(), rewardRedemptions = emptyList(), rewardDecisions = emptyList(), gardenCustomizations = emptyList())
        incoming.validateCanonicalAyahs(catalog)
        rejects { store.restore(incoming) }
        val reusedAsDefinition = foreignOption.copy(id = fixture.request.toString(), childId = fixture.child)
        val wrongKind = incoming.copy(rewardDefinitions = listOf(reusedAsDefinition))
        wrongKind.validateCanonicalAyahs(catalog)
        rejects { store.restore(wrongKind) }
        assertEquals(before, durableState(database))
    }

    @Test fun changedImmutableRequestDecisionOrGrantRollsBackProfileAndEntireRevisionState() = runBlocking {
        fullFamily()
        val source = store.snapshot()
        val before = durableState(database)
        val changedProfile = newerProfile(source)
        val changedRequest = changedProfile.copy(rewardRedemptions = source.rewardRedemptions.map {
            it.copy(title = "Different immutable request title")
        })
        changedRequest.validateCanonicalAyahs(catalog)
        rejects { store.restore(changedRequest) }
        assertEquals(before, durableState(database))
        val changedDecision = changedProfile.copy(rewardDecisions = source.rewardDecisions.map {
            if (it.kind == "APPROVE") it.copy(occurredAtMillis = it.occurredAtMillis + 1,
                stamp = it.stamp.copy(updatedAtMillis = it.stamp.updatedAtMillis + 1)) else it
        })
        changedDecision.validateCanonicalAyahs(catalog)
        rejects { store.restore(changedDecision) }
        assertEquals(before, durableState(database))
        val changedGrant = changedProfile.copy(rewardGrants = source.rewardGrants.map {
            if (it.creditedRecallCount == 1) it.copy(creditedRecallCount = 2) else it
        })
        changedGrant.validateCanonicalAyahs(catalog)
        rejects { store.restore(changedGrant) }
        assertEquals(before, durableState(database))
    }

    @Test fun twoOfflineActualRecallsForSameCreditSlotMergeAsOneStarAndConflictingRequestsStayHeld() = runBlocking {
        val child = family.createChild("Seed", AgeBand.AGES_7_TO_9).id
        family.recordRecall(creditEvidence(child, 0))
        val reward = UUID.randomUUID(); val first = UUID.randomUUID()
        rewards.saveDefinition(child, reward, ParentRewardDraft(ParentRewardKind.FAMILY_TIME, "Read together", 1), at) { }
        rewards.request(child, reward, first, at.plusMillis(1)) { }
        rewards.approve(child, first, UUID.randomUUID(), at.plusMillis(2)) { }
        rewards.deliver(child, first, UUID.randomUUID(), at.plusMillis(3)) { }
        val common = store.snapshot()
        val second = newDatabase()
        try {
            val secondStore = RoomFamilySyncStore(second, catalog) { true }
            secondStore.restore(common, approvedForeignImport = true, adoptForeignFamily = true)
            family.recordRecall(RecallEvidence("local-offline-credit", ProgressKey(ChildId.parse(child), AyahKey(1, 1)),
                true, true, true, at.plusMillis(10)))
            QuranGardenRepository(second).recordRecall(RecallEvidence("remote-offline-credit",
                ProgressKey(ChildId.parse(child), AyahKey(1, 1)), true, true, true, at.plusMillis(10)))
            val localRequest = UUID.randomUUID(); val remoteRequest = UUID.randomUUID()
            rewards.request(child, reward, localRequest, at.plusSeconds(1)) { }
            ParentRewardRepository(second).request(child, reward, remoteRequest, at.plusSeconds(1)) { }
            val remote = secondStore.snapshot()
            store.restore(remote)
            val wallet = rewards.wallet(child)
            assertEquals(3, wallet.grants.size) // Both exact source events are retained as audit evidence.
            assertEquals(2, wallet.totalEarnedStars) // Credit ordinal 2 is one logical star.
            assertEquals(0, wallet.availableStars)
            assertEquals(2, family.getProgress(child).single().successfulRecallCount)
            assertEquals(3, database.dao().countAttempts(child))
            assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, wallet.status(localRequest))
            assertEquals(ParentRewardRedemptionStatus.NEEDS_PARENT_REVIEW, wallet.status(remoteRequest))
            rejects { rewards.approve(child, localRequest, UUID.randomUUID(), at.plusSeconds(2)) { } }
            val afterMerge = durableState(database)
            store.restore(remote)
            assertEquals(afterMerge, durableState(database))
            rewards.cancel(child, remoteRequest, UUID.randomUUID(), at.plusSeconds(2)) { }
            assertEquals(0, rewards.wallet(child).availableStars)
            assertEquals(ParentRewardRedemptionStatus.PENDING_PARENT, rewards.wallet(child).status(localRequest))
            rewards.cancel(child, localRequest, UUID.randomUUID(), at.plusSeconds(3)) { }
            assertEquals(1, rewards.wallet(child).availableStars)
            assertEquals(2, family.getProgress(child).single().successfulRecallCount)
        } finally { second.close() }
    }

    @Test fun laterOfflineFailureRestoresEarlierActualCreditAndNextRecallUsesNewOrdinal() = runBlocking {
        val child = family.createChild("Seed", AgeBand.AGES_7_TO_9).id
        family.recordRecall(creditEvidence(child, 0))
        val common = store.snapshot()
        val second = newDatabase()
        try {
            val secondFamily = QuranGardenRepository(second)
            val secondStore = RoomFamilySyncStore(second, catalog) { true }
            secondStore.restore(common, approvedForeignImport = true, adoptForeignFamily = true)
            family.recordRecall(RecallEvidence("earlier-offline-credit", ProgressKey(ChildId.parse(child), AyahKey(1, 1)),
                true, true, true, at.plusMillis(10)))
            secondFamily.recordRecall(RecallEvidence("later-offline-failure", ProgressKey(ChildId.parse(child), AyahKey(1, 1)),
                false, false, false, at.plusMillis(20)))
            val creditedBranch = store.snapshot()
            val failedBranch = secondStore.snapshot()
            assertEquals(2, creditedBranch.progress.single().successfulRecallCount)
            assertEquals(1, failedBranch.progress.single().successfulRecallCount)
            store.restore(failedBranch)
            val current = family.getProgress(child).single()
            assertEquals(MemorizationStatus.NEEDS_REVIEW, current.status)
            assertEquals(2, current.successfulRecallCount)
            assertEquals(1, current.recentFailureCount)
            assertEquals(1.0, current.difficultyScore, 0.0)
            assertEquals(at.plusMillis(10), current.lastRecallAt)
            assertEquals(at.plusMillis(20), current.lastReviewedAt)
            assertEquals(at.plusMillis(20), current.nextReviewAt)
            assertEquals(2, rewards.wallet(child).totalEarnedStars)
            assertEquals(3, database.dao().countAttempts(child))
            val committed = durableState(database)
            store.restore(failedBranch)
            store.restore(creditedBranch)
            assertEquals(committed, durableState(database))
            secondStore.restore(creditedBranch)
            assertEquals(store.snapshot().progress, secondStore.snapshot().progress)
            assertEquals(2, ParentRewardRepository(second).wallet(child).totalEarnedStars)

            val afterMerge = RecallEvidence("actual-post-merge-credit", ProgressKey(ChildId.parse(child), AyahKey(1, 1)),
                true, true, true, at.plusMillis(30))
            family.recordRecall(afterMerge)
            assertEquals(MemorizationStatus.STABLE, family.getProgress(child).single().status)
            assertEquals(3, family.getProgress(child).single().successfulRecallCount)
            assertEquals(3, rewards.wallet(child).totalEarnedStars)
            assertEquals(3, rewards.wallet(child).grants.single { it.recallEventId == afterMerge.eventId }.creditedRecallCount)
            family.recordRecall(afterMerge)
            store.restore(failedBranch)
            assertEquals(3, rewards.wallet(child).totalEarnedStars)
            assertEquals(3, family.getProgress(child).single().successfulRecallCount)
        } finally { second.close() }
    }

    @Test fun revokingParentAuthorizationAtCommitRollsBackRewardRowsProfileIdentityAndTracking() = runBlocking {
        fullFamily()
        val source = store.snapshot()
        val before = durableState(database)
        val modified = newerProfile(source).copy(rewardDefinitions = source.rewardDefinitions.map {
            it.copy(title = "Parent edit after backup", stamp = SyncStamp(source.sequence + 100,
                source.deviceId, it.stamp.updatedAtMillis + 100))
        })
        modified.validateCanonicalAyahs(catalog)
        var checks = 0
        val expiring = RoomFamilySyncStore(database, catalog) { ++checks <= 3 }
        rejects { expiring.restore(modified) }
        assertEquals(4, checks)
        assertEquals(before, durableState(database))
        assertFalse(database.syncDao().identity().suppressTracking)
    }

    @Test fun malformedEarnedGrantEvidenceIsRejectedBeforeAnyMutation() = runBlocking {
        fullFamily()
        val source = store.snapshot()
        val before = durableState(database)
        val original = source.rewardGrants.first()
        val malformed = listOf(
            original.copy(recallEventId = "missing-source", grantKey = "${original.childId}:credited-recall:missing-source"),
            original.copy(creditedRecallCount = 99), original.copy(surah = 1, ayah = 2),
            original.copy(reviewAlgorithmVersion = 99), original.copy(occurredAtMillis = original.occurredAtMillis + 1))
        malformed.forEach { invalid ->
            val incoming = newerProfile(source).copy(rewardGrants = source.rewardGrants.map {
                if (it.grantKey == original.grantKey) invalid else it
            })
            rejects { store.restore(incoming) }
            assertEquals(before, durableState(database))
        }
    }

    @Test fun lockedParentCannotExportOrImportRewardSnapshots() = runBlocking {
        fullFamily()
        val original = store.snapshot()
        val before = durableState(database)
        authorized = false
        rejects { store.snapshot() }
        rejects { store.restore(original) }
        authorized = true
        assertEquals(before, durableState(database))
    }

    private data class Fixture(val child: String, val reward: UUID, val request: UUID,
        val approval: UUID, val delivery: UUID)

    private suspend fun fullFamily(): Fixture {
        val child = family.createChild("Seed", AgeBand.AGES_7_TO_9).id
        for (ordinal in 0..2) assertTrue(family.recordRecall(creditEvidence(child, ordinal)).applied)
        assertEquals(3, rewards.wallet(child).totalEarnedStars)
        assertTrue(database.dao().listUnlocks(child).any { it.ruleId == "verified-ayahs-1" })
        PassageRecallRepository(database).record(PassageRecallEvidence("passage-$child", ChildId.parse(child),
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 2, 2), true, true, false, true, true,
            at.plusSeconds(86_402)), catalog)
        assertEquals(3, rewards.wallet(child).totalEarnedStars)
        val reward = UUID.randomUUID(); val request = UUID.randomUUID()
        val approval = UUID.randomUUID(); val delivery = UUID.randomUUID()
        rewards.saveDefinition(child, reward, ParentRewardDraft(ParentRewardKind.FAMILY_TIME, "Read together", 1),
            at.plusSeconds(86_404)) { }
        rewards.request(child, reward, request, at.plusSeconds(86_405)) { }
        rewards.approve(child, request, approval, at.plusSeconds(86_406)) { }
        rewards.deliver(child, request, delivery, at.plusSeconds(86_407)) { }
        decorations.selectCustomization(child, "verified-ayahs-1", at.plusSeconds(86_408)) { }
        return Fixture(child, reward, request, approval, delivery)
    }

    private fun creditEvidence(child: String, ordinal: Int) = RecallEvidence("credit-$child-$ordinal",
        ProgressKey(ChildId.parse(child), AyahKey(1, 1)), true, true, true,
        when (ordinal) { 0 -> at; 1 -> at.plusMillis(1); else -> at.plusSeconds(86_400).plusMillis(1) })

    private fun legacy(source: FamilySnapshot, version: Int): FamilySnapshot = source.copy(schemaVersion = version,
        childSettings = if (version >= 2) source.childSettings else emptyList(),
        memorizationPlans = if (version >= 2) source.memorizationPlans else emptyList(),
        passageAttempts = if (version >= 3) source.passageAttempts else emptyList(),
        exerciseAttempts = if (version >= 3) source.exerciseAttempts else emptyList(),
        rewardDefinitions = emptyList(), rewardGrants = emptyList(), rewardRedemptions = emptyList(),
        rewardDecisions = emptyList(), gardenCustomizations = emptyList(), tombstones = source.tombstones.filter {
            it.kind.ordinal < when (version) { 1 -> 9; 2 -> 11; else -> 13 }
        })

    private fun newerProfile(source: FamilySnapshot) = source.copy(sequence = source.sequence + 100,
        children = source.children.map { it.copy(dailyAyahs = 5,
            stamp = SyncStamp(source.sequence + 100, source.deviceId, it.stamp.updatedAtMillis + 100)) })

    private fun rewardReservations(snapshot: FamilySnapshot): Set<Pair<SyncRecordKind, String>> = buildSet {
        snapshot.rewardDefinitions.forEach { add(SyncRecordKind.REWARD_DEFINITION to it.id) }
        snapshot.rewardGrants.forEach { add(SyncRecordKind.REWARD_GRANT to it.grantKey) }
        snapshot.rewardRedemptions.forEach { add(SyncRecordKind.REWARD_REDEMPTION to it.id) }
        snapshot.rewardDecisions.forEach { add(SyncRecordKind.REWARD_DECISION to it.id) }
        snapshot.gardenCustomizations.forEach { add(SyncRecordKind.GARDEN_CUSTOMIZATION to it.childId) }
    }

    /** Every owned table, including identity/revisions, is compared after a rejected transaction. */
    private fun durableState(db: QuranGardenDatabase): Map<String, List<List<String?>>> {
        val sql = db.openHelper.readableDatabase
        val tables = sql.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT IN ('android_metadata','sqlite_sequence','room_master_table') ORDER BY name")
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        return tables.associateWith { table ->
            val columnCount = sql.query("PRAGMA table_info($table)").use { it.count }
            sql.query("SELECT * FROM $table ORDER BY ${(1..columnCount).joinToString(",")}").use { cursor ->
                buildList { while (cursor.moveToNext()) add((0 until cursor.columnCount).map {
                    if (cursor.isNull(it)) null else cursor.getString(it)
                }) }
            }
        }
    }
    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Malformed, conflicting or unauthorized reward restoration must fail") }
        catch (_: IllegalArgumentException) { } catch (_: IllegalStateException) { }
    }
}
