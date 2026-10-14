package com.qurangarden.core.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.journey.FamilyChallengeCodec

/** Length-prefixed, strictly bounded schema; no Java serialization, compression or executable data. */
object FamilySnapshotCodec {
    const val MAX_PLAINTEXT_BYTES = 16 * 1024 * 1024
    private const val MAGIC = 0x51474631 // QGF1
    private const val MAX_STRING_BYTES = 768

    fun encode(snapshot: FamilySnapshot): ByteArray {
        snapshot.validate()
        val bytes = BoundedOutput(MAX_PLAINTEXT_BYTES)
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC); out.writeInt(snapshot.schemaVersion)
            out.text(snapshot.familyId); out.text(snapshot.deviceId)
            out.writeLong(snapshot.sequence); out.writeLong(snapshot.createdAtMillis)
            out.records(snapshot.children) { c ->
                text(c.id); text(c.name); text(c.ageBand); writeLong(c.createdAtMillis)
                writeInt(c.dailyAyahs); stamp(c.stamp)
            }
            out.records(snapshot.progress) { p ->
                text(p.childId); writeInt(p.surah); writeInt(p.ayah); text(p.status)
                nullableLong(p.firstLearnedAtMillis); nullableLong(p.lastRecallAtMillis)
                nullableLong(p.lastReviewedAtMillis); writeInt(p.successfulRecallCount)
                writeInt(p.recentFailureCount); writeDouble(p.difficultyScore)
                nullableLong(p.nextReviewAtMillis); writeLong(p.updatedAtMillis)
                writeInt(p.reviewAlgorithmVersion); stamp(p.stamp)
            }
            out.records(snapshot.attempts) { a ->
                text(a.eventId); text(a.childId); writeInt(a.surah); writeInt(a.ayah)
                writeBoolean(a.recalledWithoutText); writeBoolean(a.connectedRecall)
                writeBoolean(a.parentConfirmed); writeLong(a.occurredAtMillis); stamp(a.stamp)
            }
            out.records(snapshot.sessions) { s ->
                text(s.childId); writeInt(s.surah); writeInt(s.rangeStart); writeInt(s.rangeEnd)
                text(s.step); writeInt(s.repeatIndex); writeBoolean(s.recallSuccess)
                writeBoolean(s.linked); writeBoolean(s.parentConfirmed); writeLong(s.startedAtMillis)
                nullableLong(s.completedAtMillis); writeBoolean(s.textRevealed); stamp(s.stamp)
            }
            out.records(snapshot.unlocks) { u -> text(u.childId); text(u.ruleId); text(u.eventId); stamp(u.stamp) }
            out.records(snapshot.tombstones) { t ->
                writeInt(t.kind.ordinal); text(t.childId); text(t.recordKey); stamp(t.stamp)
            }
            out.records(snapshot.journeys) { j ->
                text(j.childId); text(j.localDate); text(j.journeyType); text(j.zoneId)
                writeLong(j.generatedAtMillis); writeBoolean(j.reviewOnly); writeInt(j.generationAlgorithmVersion)
                writeInt(j.reviewAlgorithmVersion); nullableLong(j.completedAtMillis); stamp(j.stamp)
            }
            out.records(snapshot.journeyItems) { j ->
                text(j.childId); text(j.localDate); text(j.journeyType); writeInt(j.stepIndex); text(j.kind)
                ayahs(j.targetAyahs); text(j.status); nullableText(j.unavailableReason); nullableText(j.contentId)
                nullableLong(j.completedAtMillis); records(j.evidenceEventIds) { text(it) }; stamp(j.stamp)
                if (snapshot.schemaVersion >= FamilySnapshot.REWARD_SCHEMA_VERSION) records(j.passageRecallTargets) { t ->
                    text(t.kind.name); writeInt(t.surah); writeInt(t.startAyah); writeInt(t.endAyah); writeInt(t.anchorAyah)
                }
            }
            out.records(snapshot.habits) { h ->
                text(h.childId); text(h.id); text(h.anchorType); text(h.labelAr); text(h.labelEn)
                writeBoolean(h.clockMinutes != null); h.clockMinutes?.let { writeInt(it) }
                writeBoolean(h.enabled); text(h.journeyType); stamp(h.stamp)
            }
            out.records(snapshot.companions) { c ->
                text(c.childId); text(c.mode); ayahs(c.ayahs); writeInt(c.repeatCount)
                writeInt(c.currentAyahIndex); writeInt(c.currentRepeatIndex); stamp(c.stamp)
            }
            // Append only. Encoding schema 1 remains byte-identical to the captured old encoder.
            if (snapshot.schemaVersion >= FamilySnapshot.SETTINGS_SCHEMA_VERSION) {
                out.records(snapshot.childSettings) { s ->
                    text(s.childId); nullableText(s.uiLanguageTag); nullableText(s.avatarRef); stamp(s.stamp)
                }
                out.records(snapshot.memorizationPlans) { p ->
                    text(p.childId); writeInt(p.surah); writeInt(p.startAyah); writeInt(p.endAyah)
                    writeInt(p.memorizationDaysMask); writeInt(p.reviewDaysMask); nullableInt(p.weeklyTargetAyahs)
                    writeInt(p.planAlgorithmVersion); stamp(p.stamp)
                }
            }
            if (snapshot.schemaVersion >= FamilySnapshot.PASSAGE_SCHEMA_VERSION) {
                out.records(snapshot.passageAttempts) { a ->
                    text(a.eventId); text(a.childId); text(a.kind); writeInt(a.surah)
                    writeInt(a.startAyah); writeInt(a.endAyah); writeInt(a.anchorAyah)
                    writeBoolean(a.hiddenText); writeBoolean(a.continuous); writeBoolean(a.assisted)
                    writeBoolean(a.succeeded); writeBoolean(a.parentConfirmed); writeLong(a.occurredAtMillis); stamp(a.stamp)
                }
                out.records(snapshot.exerciseAttempts) { a ->
                    text(a.exerciseId); text(a.childId); text(a.sessionId); text(a.kind)
                    writeInt(a.surah); writeInt(a.startAyah); writeInt(a.endAyah)
                    writeInt(a.correctItems); writeInt(a.totalItems); writeBoolean(a.assisted)
                    writeBoolean(a.selfReported); writeBoolean(a.audioRequested); nullableText(a.selectedChoiceId)
                    ayahs(a.orderedAyahs); writeLong(a.occurredAtMillis); stamp(a.stamp)
                }
            }
            if (snapshot.schemaVersion >= FamilySnapshot.REWARD_SCHEMA_VERSION) {
                out.records(snapshot.rewardDefinitions) { r ->
                    text(r.id); text(r.childId); text(r.kind); text(r.title)
                    writeInt(r.costStars); writeBoolean(r.active); stamp(r.stamp)
                }
                out.records(snapshot.rewardGrants) { r ->
                    text(r.grantKey); text(r.childId); text(r.recallEventId); writeInt(r.surah); writeInt(r.ayah)
                    writeInt(r.reviewAlgorithmVersion); writeInt(r.creditedRecallCount); writeLong(r.occurredAtMillis); stamp(r.stamp)
                }
                out.records(snapshot.rewardRedemptions) { r ->
                    text(r.id); text(r.childId); text(r.rewardId); text(r.kind); text(r.title)
                    writeInt(r.costStars); records(r.grantKeys) { text(it) }; writeLong(r.requestedAtMillis); stamp(r.stamp)
                }
                out.records(snapshot.rewardDecisions) { r ->
                    text(r.id); text(r.childId); text(r.redemptionId); text(r.kind)
                    writeLong(r.occurredAtMillis); nullableText(r.approvalId); stamp(r.stamp)
                }
                out.records(snapshot.gardenCustomizations) { r -> text(r.childId); nullableText(r.selectedRuleId); stamp(r.stamp) }
            }
            if (snapshot.schemaVersion >= FamilySnapshot.CHALLENGE_SCHEMA_VERSION) {
                out.writeBoolean(snapshot.familyChallenges != null)
                snapshot.familyChallenges?.let { ledger ->
                    val value = FamilyChallengeCodec.encode(ledger)
                    out.writeInt(value.size); out.write(value)
                }
            }
            if (snapshot.schemaVersion >= FamilySnapshot.AUDIO_READER_SCHEMA_VERSION) {
                out.records(snapshot.audioReaders) { r -> text(r.childId); text(r.readerRef); stamp(r.stamp) }
            }
        }
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): FamilySnapshot {
        require(bytes.size in 8..MAX_PLAINTEXT_BYTES) { "Invalid family backup size." }
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readInt() == MAGIC) { "Invalid family payload." }
            val version = input.readInt()
            require(version in FamilySnapshot.LEGACY_SCHEMA_VERSION..FamilySnapshot.CURRENT_SCHEMA_VERSION) {
                "Unsupported family payload version."
            }
            val familyId = input.text(); val deviceId = input.text()
            val sequence = input.readLong(); val createdAt = input.readLong()
            val children = input.records(FamilySnapshot.MAX_CHILDREN) {
                BackupChild(text(), text(), text(), readLong(), readInt(), stamp())
            }
            val progress = input.records {
                BackupProgress(text(), readInt(), readInt(), text(), nullableLong(), nullableLong(),
                    nullableLong(), readInt(), readInt(), readDouble(), nullableLong(), readLong(), readInt(), stamp())
            }
            val attempts = input.records {
                BackupAttempt(text(), text(), readInt(), readInt(), bool(), bool(), bool(), readLong(), stamp())
            }
            val sessions = input.records(FamilySnapshot.MAX_CHILDREN) {
                BackupSession(text(), readInt(), readInt(), readInt(), text(), readInt(), bool(), bool(),
                    bool(), readLong(), nullableLong(), bool(), stamp())
            }
            val unlocks = input.records { BackupUnlock(text(), text(), text(), stamp()) }
            val tombstones = input.records {
                val ordinal = readInt()
                val supportedKinds = when (version) {
                    FamilySnapshot.LEGACY_SCHEMA_VERSION -> FamilySnapshot.LEGACY_SYNC_KIND_COUNT
                    FamilySnapshot.SETTINGS_SCHEMA_VERSION -> FamilySnapshot.SETTINGS_SYNC_KIND_COUNT
                    FamilySnapshot.PASSAGE_SCHEMA_VERSION -> FamilySnapshot.PASSAGE_SYNC_KIND_COUNT
                    FamilySnapshot.REWARD_SCHEMA_VERSION, FamilySnapshot.CHALLENGE_SCHEMA_VERSION -> FamilySnapshot.REWARD_SYNC_KIND_COUNT
                    else -> SyncRecordKind.entries.size
                }
                require(ordinal in 0 until supportedKinds) { "Unknown deletion type." }
                SyncTombstone(SyncRecordKind.entries[ordinal], text(), text(), stamp())
            }
            val journeys = input.records {
                BackupJourney(text(), text(), text(), text(), readLong(), bool(), readInt(), readInt(), nullableLong(), stamp())
            }
            val journeyItems = input.records {
                val child = text(); val date = text(); val type = text(); val index = readInt(); val kind = text()
                val ayahs = ayahs(if (version >= FamilySnapshot.REWARD_SCHEMA_VERSION)
                    com.qurangarden.core.learning.PassageRecallTarget.MAX_PASSAGE_AYAH_COUNT else 20)
                val status = text(); val unavailable = nullableText(); val content = nullableText()
                val completed = nullableLong(); val evidence = records(20) { text() }; val stamp = stamp()
                val targets = if (version >= FamilySnapshot.REWARD_SCHEMA_VERSION) records(20) {
                    com.qurangarden.core.learning.PassageRecallTarget(com.qurangarden.core.learning.PassageRecallKind.valueOf(text()),
                        readInt(), readInt(), readInt(), readInt())
                } else emptyList()
                BackupJourneyItem(child, date, type, index, kind, ayahs, status, unavailable, content,
                    completed, evidence, stamp, targets)
            }
            val habits = input.records {
                BackupHabit(text(), text(), text(), text(), text(), if (bool()) readInt() else null,
                    bool(), text(), stamp())
            }
            val companions = input.records {
                BackupCompanion(text(), text(), ayahs(), readInt(), readInt(), readInt(), stamp())
            }
            val childSettings = if (version >= FamilySnapshot.SETTINGS_SCHEMA_VERSION)
                input.records(FamilySnapshot.MAX_CHILDREN) { BackupChildSettings(text(), nullableText(), nullableText(), stamp()) }
                else emptyList()
            val memorizationPlans = if (version >= FamilySnapshot.SETTINGS_SCHEMA_VERSION)
                input.records(FamilySnapshot.MAX_CHILDREN) {
                    BackupMemorizationPlan(text(), readInt(), readInt(), readInt(), readInt(), readInt(),
                        nullableInt(), readInt(), stamp())
                } else emptyList()
            val passageAttempts = if (version >= FamilySnapshot.PASSAGE_SCHEMA_VERSION) input.records {
                BackupPassageAttempt(text(), text(), text(), readInt(), readInt(), readInt(), readInt(),
                    bool(), bool(), bool(), bool(), bool(), readLong(), stamp())
            } else emptyList()
            val exerciseAttempts = if (version >= FamilySnapshot.PASSAGE_SCHEMA_VERSION)
                input.records(FamilySnapshot.MAX_EXERCISE_ATTEMPTS) {
                    BackupExerciseAttempt(text(), text(), text(), text(), readInt(), readInt(), readInt(),
                        readInt(), readInt(), bool(), bool(), bool(), nullableText(), ayahs(BackupExerciseAttempt.MAX_ORDERED_AYAHS), readLong(), stamp())
                } else emptyList()
            val rewardDefinitions = if (version >= FamilySnapshot.REWARD_SCHEMA_VERSION) input.records {
                BackupRewardDefinition(text(), text(), text(), text(), readInt(), bool(), stamp())
            } else emptyList()
            val rewardGrants = if (version >= FamilySnapshot.REWARD_SCHEMA_VERSION) input.records {
                BackupRewardGrant(text(), text(), text(), readInt(), readInt(), readInt(), readInt(), readLong(), stamp())
            } else emptyList()
            var rewardClaims = 0
            val rewardRedemptions = if (version >= FamilySnapshot.REWARD_SCHEMA_VERSION) input.records {
                val id = text(); val childId = text(); val rewardId = text(); val kind = text(); val title = text(); val cost = readInt()
                val keys = records(minOf(com.qurangarden.core.learning.ParentRewards.MAX_REWARD_COST,
                    FamilySnapshot.MAX_RECORDS - rewardClaims)) { text() }
                rewardClaims += keys.size
                BackupRewardRedemption(id, childId, rewardId, kind, title, cost, keys, readLong(), stamp())
            } else emptyList()
            val rewardDecisions = if (version >= FamilySnapshot.REWARD_SCHEMA_VERSION) input.records {
                BackupRewardDecision(text(), text(), text(), text(), readLong(), nullableText(), stamp())
            } else emptyList()
            val gardenCustomizations = if (version >= FamilySnapshot.REWARD_SCHEMA_VERSION) input.records(FamilySnapshot.MAX_CHILDREN) {
                BackupGardenCustomization(text(), nullableText(), stamp())
            } else emptyList()
            val familyChallenges = if (version >= FamilySnapshot.CHALLENGE_SCHEMA_VERSION && input.bool()) {
                val count = input.readInt()
                require(count in 56..FamilyChallengeCodec.MAX_BYTES && count <= input.available()) {
                    "Invalid private challenge section size."
                }
                FamilyChallengeCodec.decode(ByteArray(count).also(input::readFully))
            } else null
            val audioReaders = if (version >= FamilySnapshot.AUDIO_READER_SCHEMA_VERSION) input.records(FamilySnapshot.MAX_CHILDREN) {
                BackupAudioReader(text(), text(), stamp())
            } else emptyList()
            require(input.read() == -1) { "Trailing data in family payload." }
            return FamilySnapshot(version, familyId, deviceId, sequence, createdAt, children,
                progress, attempts, sessions, unlocks, tombstones, journeys, journeyItems, habits, companions,
                childSettings, memorizationPlans, passageAttempts, exerciseAttempts, rewardDefinitions,
                rewardGrants, rewardRedemptions, rewardDecisions, gardenCustomizations, familyChallenges, audioReaders).validate()
        }
    }

    /** Bound reads before allocating: works for SAF, HTTP and malicious provider streams. */
    fun readBounded(input: InputStream, maximum: Int = MAX_PLAINTEXT_BYTES): ByteArray {
        require(maximum > 0 && maximum <= MAX_PLAINTEXT_BYTES + 1024)
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            require(count > 0) { "Backup stream made no progress." }
            require(output.size() <= maximum - count) { "Backup exceeds its size limit." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_STRING_BYTES)
        writeInt(bytes.size); write(bytes)
    }
    private fun DataInputStream.text(): String {
        val size = readInt(); require(size in 0..MAX_STRING_BYTES && size <= available())
        val bytes = ByteArray(size); readFully(bytes)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    }
    private fun DataOutputStream.stamp(value: SyncStamp) {
        writeLong(value.counter); text(value.deviceId); writeLong(value.updatedAtMillis)
    }
    private fun DataInputStream.stamp() = SyncStamp(readLong(), text(), readLong())
    private fun DataOutputStream.nullableText(value: String?) { writeBoolean(value != null); if (value != null) text(value) }
    private fun DataInputStream.nullableText(): String? = if (bool()) text() else null
    private fun DataOutputStream.ayahs(values: List<AyahKey>) = records(values) { writeInt(it.surah); writeInt(it.ayah) }
    private fun DataInputStream.ayahs(maximum: Int = 20): List<AyahKey> = records(maximum) { AyahKey(readInt(), readInt()) }
    private fun DataOutputStream.nullableLong(value: Long?) { writeBoolean(value != null); if (value != null) writeLong(value) }
    private fun DataInputStream.nullableLong(): Long? = if (bool()) readLong() else null
    private fun DataOutputStream.nullableInt(value: Int?) { writeBoolean(value != null); if (value != null) writeInt(value) }
    private fun DataInputStream.nullableInt(): Int? = if (bool()) readInt() else null
    private fun DataInputStream.bool(): Boolean = when (readUnsignedByte()) {
        0 -> false; 1 -> true; else -> throw IllegalArgumentException("Invalid boolean in backup.")
    }
    private fun <T> DataOutputStream.records(values: List<T>, writeRecord: DataOutputStream.(T) -> Unit) {
        writeInt(values.size); values.forEach { writeRecord.invoke(this, it) }
    }
    private fun <T> DataInputStream.records(max: Int = FamilySnapshot.MAX_RECORDS,
        readRecord: DataInputStream.() -> T): List<T> {
        val count = readInt()
        require(count in 0..max && count <= available()) { "Invalid record count." }
        return List(count) { readRecord.invoke(this) }
    }

    private class BoundedOutput(private val maximum: Int) : ByteArrayOutputStream() {
        override fun write(value: Int) {
            require(size() < maximum) { "Family backup exceeds its size limit." }
            super.write(value)
        }
        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            require(length >= 0 && size() <= maximum - length) { "Family backup exceeds its size limit." }
            super.write(bytes, offset, length)
        }
    }
}
