package com.qurangarden.core.sync

import com.qurangarden.core.journey.*
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.*
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SnapshotV5ChallengeTest {
    private fun id(n: Int) = UUID.fromString("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}")
    private val family = id(1)
    private val device = id(2).toString()
    private val child = ChildId(id(3))
    private val sibling = ChildId(id(4))
    private fun at(value: Long) = Instant.ofEpochMilli(value)
    private fun stamp(time: Long = 300, counter: Long = 2) = SyncStamp(counter, device, time)
    private fun snapshot(): FamilySnapshot {
        val parent = FamilyChallengeActor.Parent(family, family)
        var ledger = FamilyChallenges.create(FamilyChallengeLedger(family), parent,
            FamilyChallenge(id(10), family, family, FamilyChallengeFocus.VERIFIED_RECALL, 7, 3, at(100)))
        listOf(child to "Green Palm", sibling to "Blue River").forEachIndexed { index, (owner, alias) ->
            val invitation = FamilyChallengeInvitation(id(11 + index), id(10), family, owner, family, alias,
                id(21 + index), at(101), (index + 1).toString().repeat(64), at(10_000))
            ledger = FamilyChallenges.invite(ledger, parent, invitation, setOf(child, sibling), setOf("Fixture alpha", "Fixture beta"))
            val actor = FamilyChallengeActor.Child(family, owner)
            ledger = FamilyChallenges.accept(ledger, actor, invitation.id, invitation.code, at(102), 3)
            ledger = FamilyChallenges.submitRecall(ledger, actor, invitation.id, RecallEvidence("actual-${owner.value}",
                ProgressKey(owner, AyahKey(1, 1)), true, true, true, at(300)), at(301))
        }
        return FamilySnapshot(schemaVersion = 5, familyId = family.toString(), deviceId = device, sequence = 20,
            createdAtMillis = 500, children = listOf(child, sibling).mapIndexed { index, owner ->
                BackupChild(owner.toString(), if (index == 0) "Fixture alpha" else "Fixture beta", "AGES_7_TO_9", 10, 3, stamp()) },
            progress = listOf(child, sibling).map { owner -> BackupProgress(owner.toString(), 1, 1, "MEMORIZED",
                300, 300, 300, 1, 0, 0.0, 86_400_300, 300, 1, stamp()) },
            attempts = listOf(child, sibling).map { owner -> BackupAttempt("actual-${owner.value}", owner.toString(),
                1, 1, true, true, true, 300, stamp()) }, sessions = emptyList(), unlocks = emptyList(),
            rewardGrants = listOf(child, sibling).map { owner -> BackupRewardGrant("$owner:credited-recall:actual-${owner.value}",
                owner.toString(), "actual-${owner.value}", 1, 1, 1, 1, 300, stamp()) }, familyChallenges = ledger)
    }

    @Test fun capturedActualPreChallengeVersionFourVectorsRemainByteIdentical() {
        val hashes = mapOf("empty" to "f286f8eb7ce7c694c61254a7e2a737b00ff6bab11884697c90caf8ba76c16a5d",
            "representative" to "edc0b4d5e122b5ea7b538fa188c5e4870486bcd19dce6b37c74ebdda4ede0cc4")
        hashes.forEach { (name, hash) ->
            val bytes = Base64.getMimeDecoder().decode(checkNotNull(javaClass.getResourceAsStream(
                "/sync/family-snapshot-v4-$name.base64")).bufferedReader().use { it.readText() })
            assertEquals(hash, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
            val restored = FamilySnapshotCodec.decode(bytes)
            assertEquals(4, restored.schemaVersion); assertNull(restored.familyChallenges)
            assertArrayEquals(bytes, FamilySnapshotCodec.encode(restored))
        }
    }

    @Test fun schemaFiveRoundTripPreservesActualCreditConsentAndFamilyOwnedParticipants() {
        val value = snapshot().validate()
        assertEquals(5, value.schemaVersion)
        val restored = FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value))
        assertEquals(value, restored)
        assertEquals(2, restored.familyChallenges!!.contributions.size)
        assertEquals(value, FamilySnapshotMerger.merge(value, restored))
        assertEquals(value.progress, restored.progress); assertEquals(value.rewardGrants, restored.rewardGrants)
    }

    @Test fun oldSchemasCannotCarryChallengeRecordsAndOldNullFieldsCannotDeleteParticipation() {
        val value = snapshot()
        listOf(1, 2, 3, 4).forEach { version ->
            assertThrows(IllegalArgumentException::class.java) { value.copy(schemaVersion = version).validate() }
            val old = value.copy(schemaVersion = version, familyChallenges = null,
                rewardGrants = if (version < 4) emptyList() else value.rewardGrants)
            assertEquals(value.familyChallenges, FamilySnapshotMerger.merge(value, old).familyChallenges)
            assertEquals(value.familyChallenges, FamilySnapshotMerger.merge(old, value).familyChallenges)
        }
    }

    @Test fun uncreditedSuccessfulPracticeCannotBecomeChallengeScoreOnRestore() {
        assertThrows(IllegalArgumentException::class.java) { snapshot().copy(rewardGrants = emptyList()).validate() }
        val value = snapshot()
        assertThrows(IllegalArgumentException::class.java) {
            value.copy(attempts = value.attempts.map { if (it.childId == child.toString()) it.copy(parentConfirmed = false) else it }).validate()
        }
    }

    @Test fun foreignFamilyUnknownChildAndUnreservedDeletionMetadataAreRejected() {
        val value = snapshot()
        assertThrows(IllegalArgumentException::class.java) { value.copy(familyChallenges = FamilyChallengeLedger(id(90))).validate() }
        assertThrows(IllegalArgumentException::class.java) {
            value.copy(familyChallenges = FamilyChallengeLedger(family, deletedChildren = setOf(ChildId(id(90))))).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            value.copy(children = value.children.filter { it.id != child.toString() }, progress = emptyList(),
                attempts = emptyList(), rewardGrants = emptyList()).validate()
        }
    }

    @Test fun olderClientChildDeletionErasesOnlyThatAliasAndContributionInEitherMergeOrder() {
        val value = snapshot()
        val oldDelete = value.copy(schemaVersion = 4, familyChallenges = null,
            children = value.children.filter { it.id != child.toString() },
            progress = value.progress.filter { it.childId != child.toString() },
            attempts = value.attempts.filter { it.childId != child.toString() },
            rewardGrants = value.rewardGrants.filter { it.childId != child.toString() },
            tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD, child.toString(), child.toString(), stamp(400, 5))))
        val a = FamilySnapshotMerger.merge(value, oldDelete)
        val b = FamilySnapshotMerger.merge(oldDelete, value)
        assertEquals(a.familyChallenges, b.familyChallenges)
        assertEquals(setOf(child), a.familyChallenges!!.deletedChildren)
        assertEquals(listOf(sibling), a.familyChallenges!!.invitations.map { it.childId })
        assertEquals(listOf(sibling), a.familyChallenges!!.contributions.map { it.childId })
        val bytes = FamilySnapshotCodec.encode(a)
        assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("Green Palm"))
        assertEquals(a.familyChallenges, FamilySnapshotMerger.merge(a, value).familyChallenges)
        assertEquals(a, FamilySnapshotCodec.decode(bytes))
    }

    @Test fun foreignEducationalImportNeverRebindsPrivateAudienceOrAliasConsent() {
        val incoming = snapshot()
        val empty = incoming.copy(familyId = id(90).toString(), children = emptyList(), progress = emptyList(),
            attempts = emptyList(), rewardGrants = emptyList(), familyChallenges = null)
        val imported = FamilySnapshotMerger.importForeign(empty, incoming, approvedForeignImport = true)
        assertEquals(empty.familyId, imported.familyId)
        assertEquals(incoming.children, imported.children)
        assertNull(imported.familyChallenges)
    }
}
