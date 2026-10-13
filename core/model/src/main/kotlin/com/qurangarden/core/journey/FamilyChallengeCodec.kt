package com.qurangarden.core.journey

import com.qurangarden.core.model.ChildId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.util.UUID

/** Bounded inert family data, never Java serialization, child names or executable content. */
object FamilyChallengeCodec {
    const val MAX_BYTES = 8 * 1024 * 1024
    private const val MAGIC = 0x51474331 // QGC1
    private const val VERSION = 1

    fun encode(ledger: FamilyChallengeLedger): ByteArray {
        val bytes = BoundedOutput()
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC); out.writeInt(VERSION); out.uuid(ledger.familyId)
            out.records(ledger.challenges) { c ->
                uuid(c.id); uuid(c.ownerParentId); writeInt(c.focus.ordinal); writeInt(c.durationDays)
                writeInt(c.targetCount); time(c.createdAt)
            }
            out.records(ledger.invitations) { i ->
                uuid(i.id); uuid(i.challengeId); uuid(i.childId.value); uuid(i.parentId)
                text(i.alias, 96); uuid(i.consentId); time(i.consentAt); text(i.code, 64); time(i.expiresAt)
            }
            out.records(ledger.acceptances) { a ->
                uuid(a.invitationId); uuid(a.childId.value); time(a.acceptedAt); writeInt(a.acceptedTargetCount)
            }
            out.records(ledger.exits) { e ->
                uuid(e.id); uuid(e.invitationId); uuid(e.childId.value); writeInt(e.kind.ordinal); time(e.occurredAt)
                writeBoolean(e.parentId != null); e.parentId?.let { uuid(it) }
            }
            out.records(ledger.cancellations) { c -> uuid(c.id); uuid(c.challengeId); uuid(c.parentId); time(c.occurredAt) }
            out.records(ledger.contributions) { c ->
                uuid(c.invitationId); uuid(c.childId.value); writeInt(c.kind.ordinal)
                text(c.evidenceEventId, 512); time(c.evidenceOccurredAt); time(c.submittedAt)
            }
            out.records(ledger.goalUpdates) { g ->
                uuid(g.id); uuid(g.challengeId); uuid(g.parentId); writeInt(g.targetCount); time(g.occurredAt)
            }
            out.records(ledger.deletedChildren.sortedBy { it.toString() }) { uuid(it.value) }
        }
        val value = bytes.toByteArray()
        validateCapacity(ledger, value.size)
        return value
    }

    fun decode(bytes: ByteArray): FamilyChallengeLedger {
        require(bytes.size in 56..MAX_BYTES) { "Invalid private challenge payload size." }
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readInt() == MAGIC && input.readInt() == VERSION) { "Unsupported private challenge data." }
            val family = input.uuid()
            var remaining = FamilyChallenges.MAX_RECORDS
            fun <T> records(read: DataInputStream.() -> T): List<T> {
                val count = input.readInt()
                require(count in 0..remaining && count <= input.available()) { "Invalid challenge record count." }
                remaining -= count
                return List(count) { read(input) }
            }
            val challenges = records {
                FamilyChallenge(uuid(), family, uuid(), enum<FamilyChallengeFocus>(), readInt(), readInt(), time())
            }
            val invitations = records {
                FamilyChallengeInvitation(uuid(), uuid(), family, ChildId(uuid()), uuid(), text(96), uuid(),
                    time(), text(64), time())
            }
            val acceptances = records { FamilyChallengeAcceptance(uuid(), ChildId(uuid()), time(), readInt()) }
            val exits = records {
                FamilyChallengeExit(uuid(), uuid(), ChildId(uuid()), enum<FamilyChallengeExitKind>(), time(),
                    if (bool()) uuid() else null)
            }
            val cancellations = records { FamilyChallengeCancellation(uuid(), uuid(), uuid(), time()) }
            val contributions = records {
                FamilyChallengeContribution(uuid(), ChildId(uuid()), enum<FamilyChallengeEvidenceKind>(), text(512), time(), time())
            }
            val goals = records { FamilyChallengeGoalUpdate(uuid(), uuid(), uuid(), readInt(), time()) }
            val deleted = records { ChildId(uuid()) }
            require(deleted.distinct().size == deleted.size) { "Duplicate deleted child identity." }
            require(input.read() == -1) { "Trailing private challenge data." }
            return FamilyChallengeLedger(family, challenges, invitations, acceptances, exits, cancellations,
                contributions, goals, deleted.toSet()).also { validateCapacity(it, bytes.size) }
        }
    }

    private fun DataOutputStream.uuid(value: UUID) { writeLong(value.mostSignificantBits); writeLong(value.leastSignificantBits) }
    private fun validateCapacity(ledger: FamilyChallengeLedger, size: Int) {
        if (size.toLong() + ledger.requiredTerminalBytes() > MAX_BYTES) {
            throw FamilyChallengeCapacityException("Private challenge withdrawal byte reserve is exhausted.")
        }
    }
    private fun DataInputStream.uuid() = UUID(readLong(), readLong())
    private fun DataOutputStream.time(value: Instant) { writeLong(value.toEpochMilli()) }
    private fun DataInputStream.time(): Instant { val value = readLong(); require(value >= 0); return Instant.ofEpochMilli(value) }
    private fun DataOutputStream.text(value: String, maximum: Int) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= maximum)
        require(Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString() == value) { "Invalid challenge text encoding." }
        writeInt(bytes.size); write(bytes)
    }
    private fun DataInputStream.text(maximum: Int): String {
        val count = readInt(); require(count in 0..maximum && count <= available())
        val bytes = ByteArray(count); readFully(bytes)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    }
    private inline fun <reified T : Enum<T>> DataInputStream.enum(): T {
        val ordinal = readInt(); val values = enumValues<T>()
        require(ordinal in values.indices) { "Unknown private challenge record type." }
        return values[ordinal]
    }
    private fun DataInputStream.bool(): Boolean = when (readUnsignedByte()) {
        0 -> false; 1 -> true; else -> throw IllegalArgumentException("Invalid private challenge boolean.")
    }
    private fun <T> DataOutputStream.records(values: List<T>, write: DataOutputStream.(T) -> Unit) {
        writeInt(values.size); values.forEach { write(it) }
    }
    private class BoundedOutput : ByteArrayOutputStream() {
        override fun write(value: Int) {
            if (size() >= MAX_BYTES) throw FamilyChallengeCapacityException("Private challenge byte capacity reached.")
            super.write(value)
        }
        override fun write(bytes: ByteArray, offset: Int, count: Int) {
            require(count >= 0)
            if (size() > MAX_BYTES - count) throw FamilyChallengeCapacityException("Private challenge byte capacity reached.")
            super.write(bytes, offset, count)
        }
    }
}
