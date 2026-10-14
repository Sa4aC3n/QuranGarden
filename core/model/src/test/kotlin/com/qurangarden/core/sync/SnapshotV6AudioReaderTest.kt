package com.qurangarden.core.sync

import com.qurangarden.core.audio.AudioReader
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class SnapshotV6AudioReaderTest {
    private val family = "00000000-0000-4000-8000-000000000001"
    private val device = "00000000-0000-4000-8000-000000000002"
    private val child = "00000000-0000-4000-8000-000000000003"
    private val sibling = "00000000-0000-4000-8000-000000000004"
    private fun stamp(time: Long = 100, counter: Long = 2) = SyncStamp(counter, device, time)
    private fun snapshot() = FamilySnapshot(familyId = family, deviceId = device, sequence = 20, createdAtMillis = 500,
        children = listOf(BackupChild(child, "Fixture alpha", "AGES_7_TO_9", 10, 3, stamp()),
            BackupChild(sibling, "Fixture beta", "AGES_7_TO_9", 10, 3, stamp())),
        progress = emptyList(), attempts = emptyList(), sessions = emptyList(), unlocks = emptyList(),
        audioReaders = listOf(BackupAudioReader(child, AudioReader.SUDAIS.stableRef, stamp(300, 4))))
    private fun legacy(version: Int) = snapshot().copy(schemaVersion = version, audioReaders = emptyList())

    @Test fun actualPreReaderVersionFiveEncoderVectorsRemainByteIdenticalIncludingPrivateFamilyConsent() {
        val hashes = mapOf("empty" to "4431e287bbf41354c5d461151a880e5080cd6d3d0946e62cbf669f54d655a0bb",
            "representative" to "ffbdf79330c7fa9c6fe579da16d9a995c12720cd99f76abbe8785b30b7cc398b")
        hashes.forEach { (name, hash) ->
            val bytes = Base64.getMimeDecoder().decode(checkNotNull(javaClass.getResourceAsStream(
                "/sync/family-snapshot-v5-$name.base64")).bufferedReader().use { it.readText() })
            assertEquals(hash, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
            val restored = FamilySnapshotCodec.decode(bytes)
            assertEquals(5, restored.schemaVersion); assertTrue(restored.audioReaders.isEmpty())
            if (name == "representative") assertEquals(2, restored.familyChallenges!!.invitations.size)
            assertArrayEquals(bytes, FamilySnapshotCodec.encode(restored))
        }
    }

    @Test fun independentReaderKindAppendsOrdinalEighteenAndVersionSixRoundTripsEveryChoice() {
        assertEquals(18, SyncRecordKind.CHILD_AUDIO_READER.ordinal)
        val value = snapshot().copy(audioReaders = snapshot().audioReaders +
            BackupAudioReader(sibling, AudioReader.MISHARY.stableRef, stamp(400, 5)))
        assertEquals(6, value.schemaVersion)
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        assertTrue(value.progress.isEmpty()); assertTrue(value.attempts.isEmpty())
    }

    @Test fun olderSnapshotAbsenceCannotResetReaderEvenWhenUnrelatedSettingsAreNewer() {
        val value = snapshot()
        listOf(1, 2, 3, 4, 5).forEach { version ->
            val old = legacy(version).copy(childSettings = if (version == 1) emptyList() else
                listOf(BackupChildSettings(child, "en", "flower", stamp(1000, 10))))
            assertEquals(value.audioReaders, FamilySnapshotMerger.merge(value, old).audioReaders)
            assertEquals(value.audioReaders, FamilySnapshotMerger.merge(old, value).audioReaders)
        }
    }

    @Test fun schemasOneThroughFiveCannotSmuggleNewReaderRowsOrDeletionOrdinals() {
        val deletion = snapshot().copy(audioReaders = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.CHILD_AUDIO_READER, child, child, stamp(400, 5))))
        val bytes = FamilySnapshotCodec.encode(deletion)
        listOf(1, 2, 3, 4, 5).forEach { version ->
            assertThrows(IllegalArgumentException::class.java) { snapshot().copy(schemaVersion = version).validate() }
            assertThrows(IllegalArgumentException::class.java) { deletion.copy(schemaVersion = version).validate() }
            assertThrows(IllegalArgumentException::class.java) {
                FamilySnapshotCodec.decode(bytes.copyOf().also { ByteBuffer.wrap(it).putInt(4, version) })
            }
        }
    }

    @Test fun duplicateUnknownForeignAndPreProfileReaderChoicesFailBeforeMutation() {
        val value = snapshot(); val row = value.audioReaders.single()
        listOf(listOf(row, row), listOf(row.copy(readerRef = "https://arbitrary.example/reader.mp3")),
            listOf(row.copy(readerRef = "Sudais")), listOf(row.copy(childId = "00000000-0000-4000-8000-000000000099")),
            listOf(row.copy(stamp = stamp(9)))).forEach { records ->
            assertThrows(IllegalArgumentException::class.java) { value.copy(audioReaders = records).validate() }
        }
        assertThrows(IllegalArgumentException::class.java) {
            value.copy(audioReaders = listOf(row.copy(stamp = stamp(300, 21)))).validate()
        }
    }

    @Test fun readerAndLanguageHaveIndependentStampsAndReplayAddsNoChoicesOrLearningCredit() {
        val value = snapshot().copy(childSettings = listOf(BackupChildSettings(child, "en", "flower", stamp(1000, 10))))
        val newerReader = snapshot().copy(audioReaders = listOf(BackupAudioReader(child,
            AudioReader.MISHARY.stableRef, stamp(400, 5))), childSettings = listOf(BackupChildSettings(child, "ar", "leaf", stamp(200, 3))))
        val result = FamilySnapshotMerger.merge(value, newerReader)
        assertEquals(AudioReader.MISHARY.stableRef, result.audioReaders.single().readerRef)
        assertEquals("en", result.childSettings.single().uiLanguageTag)
        assertEquals(result, FamilySnapshotMerger.merge(result, result))
        assertTrue(result.progress.isEmpty()); assertTrue(result.rewardGrants.isEmpty())
    }

    @Test fun scopedReaderTombstoneClearsOnlyItsChoiceAndOlderReaderReplayCannotRestoreIt() {
        val value = snapshot().copy(audioReaders = snapshot().audioReaders +
            BackupAudioReader(sibling, AudioReader.SUDAIS.stableRef, stamp(350, 4)))
        val deletion = value.copy(audioReaders = value.audioReaders.filter { it.childId != child },
            tombstones = listOf(SyncTombstone(SyncRecordKind.CHILD_AUDIO_READER, child, child, stamp(400, 5))))
        val result = FamilySnapshotMerger.merge(value, deletion)
        assertEquals(listOf(sibling), result.audioReaders.map { it.childId })
        assertEquals(result.audioReaders, FamilySnapshotMerger.merge(result, value).audioReaders)
        assertEquals(value.children, result.children)
    }

    @Test fun newerExplicitChoiceCanFollowReaderClearButPermanentChildDeletionAlwaysWins() {
        val value = snapshot()
        val cleared = value.copy(audioReaders = emptyList(), tombstones = listOf(
            SyncTombstone(SyncRecordKind.CHILD_AUDIO_READER, child, child, stamp(400, 5))))
        val newer = value.copy(audioReaders = listOf(BackupAudioReader(child, AudioReader.MISHARY.stableRef, stamp(500, 6))))
        assertEquals(newer.audioReaders, FamilySnapshotMerger.merge(cleared, newer).audioReaders)
        val oldChildDelete = legacy(5).copy(children = value.children.filter { it.id != child }, tombstones = listOf(
            SyncTombstone(SyncRecordKind.CHILD, child, child, stamp(450, 5))))
        val deleted = FamilySnapshotMerger.merge(newer, oldChildDelete)
        assertTrue(deleted.audioReaders.isEmpty())
        assertTrue(deleted.tombstones.any { it.kind == SyncRecordKind.CHILD_AUDIO_READER && it.childId == child })
        assertTrue(FamilySnapshotMerger.merge(deleted, newer).audioReaders.isEmpty())
    }

    @Test fun identicalReaderRevisionCannotDescribeDifferentParentChoices() {
        val a = snapshot()
        val b = a.copy(audioReaders = a.audioReaders.map { it.copy(readerRef = AudioReader.MISHARY.stableRef) })
        assertThrows(IllegalArgumentException::class.java) { FamilySnapshotMerger.merge(a, b) }
    }
}
