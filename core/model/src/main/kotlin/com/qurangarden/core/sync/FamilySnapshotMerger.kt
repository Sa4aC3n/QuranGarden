package com.qurangarden.core.sync

import com.qurangarden.core.journey.FamilyChallenges
import com.qurangarden.core.model.ChildId

import com.qurangarden.core.model.MemorizationStatus

/** Deterministic, idempotent snapshot union. Never adds recall counts or awards progress. */
object FamilySnapshotMerger {
    fun merge(local: FamilySnapshot, incoming: FamilySnapshot): FamilySnapshot {
        local.validate(); incoming.validate()
        require(local.familyId == incoming.familyId) { "Backup belongs to a different family." }
        validateLegacyEventIdentities(local.attempts + incoming.attempts, local.tombstones + incoming.tombstones)
        require((local.attempts + incoming.attempts).map { it.eventId }.toSet()
            .intersect((local.passageAttempts + incoming.passageAttempts).map { it.eventId }.toSet()).isEmpty()) {
            "Passage and single-ayah events cannot share an identifier."
        }
        validatePassageEventIdentities(local.attempts + incoming.attempts,
            local.passageAttempts + incoming.passageAttempts, local.tombstones + incoming.tombstones)
        validateExerciseEventIdentities(local.attempts + incoming.attempts,
            local.passageAttempts + incoming.passageAttempts, local.exerciseAttempts + incoming.exerciseAttempts,
            local.tombstones + incoming.tombstones)
        validateRewardIdentities(local.rewardDefinitions + incoming.rewardDefinitions,
            local.rewardRedemptions + incoming.rewardRedemptions, local.rewardDecisions + incoming.rewardDecisions,
            local.tombstones + incoming.tombstones)
        val existingTombstones = union(local.tombstones, incoming.tombstones, ::tombstoneKey, { it.stamp })
        // Child UUID deletion is permanent. A new profile must receive a new UUID.
        val childDeletions = existingTombstones.filter { it.kind == SyncRecordKind.CHILD }.associateBy { it.childId }
        val deadChildren = childDeletions.keys
        // An older device can delete a child without knowing their V3 passage records.
        // Retain known immutable IDs in portable history even when SQL tracking is suppressed
        // during restore; the child's durable deletion revision authorizes this derived delete.
        val knownDeletionKeys = existingTombstones.map(::tombstoneKey).toSet()
        val derivedAttemptDeletions = (local.attempts + incoming.attempts)
            .filter { it.childId in deadChildren }.groupBy { it.eventId }.values.mapNotNull { events ->
                val event = events.first()
                val childDeletion = childDeletions.getValue(event.childId)
                SyncTombstone(SyncRecordKind.ATTEMPT, event.childId, event.eventId,
                    childDeletion.stamp.copy(updatedAtMillis = maxOf(childDeletion.stamp.updatedAtMillis,
                        events.maxOf { it.stamp.updatedAtMillis }))).takeIf { tombstoneKey(it) !in knownDeletionKeys }
            }
        val derivedPassageDeletions = (local.passageAttempts + incoming.passageAttempts)
            .filter { it.childId in deadChildren }.groupBy { it.eventId }.values.mapNotNull { events ->
                val event = events.first()
                val childDeletion = childDeletions.getValue(event.childId)
                SyncTombstone(SyncRecordKind.PASSAGE_ATTEMPT, event.childId, event.eventId,
                    childDeletion.stamp.copy(updatedAtMillis = maxOf(childDeletion.stamp.updatedAtMillis,
                        events.maxOf { it.stamp.updatedAtMillis }))).takeIf { tombstoneKey(it) !in knownDeletionKeys }
            }
        val derivedExerciseDeletions = (local.exerciseAttempts + incoming.exerciseAttempts)
            .filter { it.childId in deadChildren }.groupBy { it.exerciseId }.values.mapNotNull { events ->
                val event = events.first()
                val childDeletion = childDeletions.getValue(event.childId)
                SyncTombstone(SyncRecordKind.EXERCISE_ATTEMPT, event.childId, event.exerciseId,
                    childDeletion.stamp.copy(updatedAtMillis = maxOf(childDeletion.stamp.updatedAtMillis,
                        events.maxOf { it.stamp.updatedAtMillis }))).takeIf { tombstoneKey(it) !in knownDeletionKeys }
            }
        // Older clients know neither reward rows nor customization. Keep identity reservations
        // when they permanently delete the owning child, including an erased definition still
        // referenced by an immutable request snapshot.
        val derivedRewardDeletions = buildList {
            fun retain(kind: SyncRecordKind, childId: String, key: String, stamp: SyncStamp) {
                val childDeletion = childDeletions[childId] ?: return
                val deletion = SyncTombstone(kind, childId, key, childDeletion.stamp.copy(
                    updatedAtMillis = maxOf(childDeletion.stamp.updatedAtMillis, stamp.updatedAtMillis)))
                if (tombstoneKey(deletion) !in knownDeletionKeys) add(deletion)
            }
            (local.rewardDefinitions + incoming.rewardDefinitions).forEach {
                retain(SyncRecordKind.REWARD_DEFINITION, it.childId, it.id, it.stamp)
            }
            (local.rewardGrants + incoming.rewardGrants).forEach {
                retain(SyncRecordKind.REWARD_GRANT, it.childId, it.grantKey, it.stamp)
            }
            (local.rewardRedemptions + incoming.rewardRedemptions).forEach {
                retain(SyncRecordKind.REWARD_REDEMPTION, it.childId, it.id, it.stamp)
                retain(SyncRecordKind.REWARD_DEFINITION, it.childId, it.rewardId, it.stamp)
            }
            (local.rewardDecisions + incoming.rewardDecisions).forEach {
                retain(SyncRecordKind.REWARD_DECISION, it.childId, it.id, it.stamp)
            }
            (local.gardenCustomizations + incoming.gardenCustomizations).forEach {
                retain(SyncRecordKind.GARDEN_CUSTOMIZATION, it.childId, it.childId, it.stamp)
            }
            (local.audioReaders + incoming.audioReaders).forEach {
                retain(SyncRecordKind.CHILD_AUDIO_READER, it.childId, it.childId, it.stamp)
            }
        }.groupBy(::tombstoneKey).values.map { revisions -> revisions.maxWith(compareBy<SyncTombstone> {
            it.stamp.updatedAtMillis
        }.thenBy { it.stamp }) }
        val tombstones = (existingTombstones + derivedAttemptDeletions + derivedPassageDeletions + derivedExerciseDeletions +
            derivedRewardDeletions)
            .sortedBy(::tombstoneKey)
        val deletionByKey = tombstones.associateBy(::tombstoneKey)
        fun visible(kind: SyncRecordKind, childId: String, key: String, stamp: SyncStamp): Boolean {
            if (childId in deadChildren) return false
            val deletion = deletionByKey["${kind.name}:$childId:$key"] ?: return true
            // An immutable evidence ID is never freed by deletion. The erased payload
            // cannot be compared with a later purported replacement of the same event.
            if (kind in setOf(SyncRecordKind.ATTEMPT, SyncRecordKind.PASSAGE_ATTEMPT, SyncRecordKind.EXERCISE_ATTEMPT) ||
                kind in PERMANENT_REWARD_DELETION_KINDS) return false
            return compareMutation(stamp, deletion.stamp) > 0
        }
        val children = union(local.children, incoming.children, { it.id }, { it.stamp })
            .filter { visible(SyncRecordKind.CHILD, it.id, it.id, it.stamp) }
        val alive = children.map { it.id }.toSet()
        // A source grant has already been checked against its own durable credited progress.
        // A later offline failure from a stale device must retain that earned history while
        // remaining the current care assessment. Keys without grants keep legacy merge rules.
        val grantBackedProgress = (local.rewardGrants + incoming.rewardGrants)
            .map { progressKey(it.childId, it.surah, it.ayah) }.toSet()
        val progress = union(local.progress, incoming.progress,
            { progressKey(it.childId, it.surah, it.ayah) }, { it.stamp },
            choose = { a, b ->
                if (progressKey(a.childId, a.surah, a.ayah) in grantBackedProgress) {
                    mergeGrantedProgress(a, b)
                } else {
                    // A backup's Lamport clock cannot cause older progress to replace newer work.
                    when {
                        a.updatedAtMillis > b.updatedAtMillis -> a
                        b.updatedAtMillis > a.updatedAtMillis -> b
                        else -> latest(a, b, a.stamp, b.stamp)
                    }
                }
            }).filter { it.childId in alive && visible(SyncRecordKind.PROGRESS, it.childId,
                progressKey(it.childId, it.surah, it.ayah), it.stamp) }
        val attempts = union(local.attempts, incoming.attempts, { it.eventId }, { it.stamp },
            choose = { a, b ->
                require(a.copy(stamp = b.stamp) == b) { "Recall event identifier has conflicting evidence." }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.ATTEMPT, it.childId, it.eventId, it.stamp) }
        val passageAttempts = union(local.passageAttempts, incoming.passageAttempts, { it.eventId }, { it.stamp },
            choose = { a, b ->
                require(a.copy(stamp = b.stamp) == b) { "Passage event identifier has conflicting evidence." }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.PASSAGE_ATTEMPT, it.childId, it.eventId, it.stamp) }
        val exerciseAttempts = union(local.exerciseAttempts, incoming.exerciseAttempts, { it.exerciseId }, { it.stamp },
            choose = { a, b ->
                require(a.copy(stamp = b.stamp) == b) { "Exercise identity has conflicting practice evidence." }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.EXERCISE_ATTEMPT, it.childId, it.exerciseId, it.stamp) }
        val sessions = union(local.sessions, incoming.sessions, { it.childId }, { it.stamp })
            .filter { it.childId in alive && visible(SyncRecordKind.SESSION, it.childId, it.childId, it.stamp) }
        val unlocks = union(local.unlocks, incoming.unlocks, { "${it.childId}:${it.ruleId}" }, { it.stamp })
            .filter { it.childId in alive && visible(SyncRecordKind.UNLOCK, it.childId, "${it.childId}:${it.ruleId}", it.stamp) }
        val journeys = union(local.journeys, incoming.journeys,
            { journeyKey(it.childId, it.localDate, it.journeyType) }, { it.stamp })
            .filter { it.childId in alive && visible(SyncRecordKind.JOURNEY, it.childId,
                journeyKey(it.childId, it.localDate, it.journeyType), it.stamp) }
        val journeyIds = journeys.map { journeyKey(it.childId, it.localDate, it.journeyType) }.toSet()
        val items = union(local.journeyItems, incoming.journeyItems,
            { "${journeyKey(it.childId, it.localDate, it.journeyType)}:${it.stepIndex}" }, { it.stamp })
            .filter { it.childId in alive && journeyKey(it.childId, it.localDate, it.journeyType) in journeyIds &&
                visible(SyncRecordKind.JOURNEY_ITEM, it.childId,
                    "${journeyKey(it.childId, it.localDate, it.journeyType)}:${it.stepIndex}", it.stamp) }
        val habits = union(local.habits, incoming.habits, { "${it.childId}:${it.id}" }, { it.stamp })
            .filter { it.childId in alive && visible(SyncRecordKind.HABIT, it.childId, "${it.childId}:${it.id}", it.stamp) }
        val companions = union(local.companions, incoming.companions, { it.childId }, { it.stamp })
            .filter { it.childId in alive && visible(SyncRecordKind.COMPANION, it.childId, it.childId, it.stamp) }
        // Missing optional fields in V1 (or V2) are not deletions. Only an explicit scoped
        // tombstone may clear a setting/plan; permanent child deletion always removes both.
        val childSettings = union(local.childSettings, incoming.childSettings, { it.childId }, { it.stamp })
            .filter { it.childId in alive && visible(SyncRecordKind.CHILD_SETTINGS, it.childId, it.childId, it.stamp) }
        val memorizationPlans = union(local.memorizationPlans, incoming.memorizationPlans, { it.childId }, { it.stamp })
            .filter { it.childId in alive && visible(SyncRecordKind.MEMORIZATION_PLAN, it.childId, it.childId, it.stamp) }
        val rewardDefinitions = union(local.rewardDefinitions, incoming.rewardDefinitions, { it.id }, { it.stamp },
            choose = { a, b ->
                require(a.stamp.updatedAtMillis != b.stamp.updatedAtMillis || a.copy(stamp = b.stamp) == b) {
                    "A definition update time identifies different reward payloads."
                }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.REWARD_DEFINITION, it.childId, it.id, it.stamp) }
        val rewardGrants = union(local.rewardGrants, incoming.rewardGrants, { it.grantKey }, { it.stamp },
            choose = { a, b ->
                require(a.copy(stamp = b.stamp) == b) { "Star grant identity has conflicting credit evidence." }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.REWARD_GRANT, it.childId, it.grantKey, it.stamp) }
        val rewardRedemptions = union(local.rewardRedemptions.map { it.copy(grantKeys = it.grantKeys.sorted()) },
            incoming.rewardRedemptions.map { it.copy(grantKeys = it.grantKeys.sorted()) }, { it.id }, { it.stamp },
            choose = { a, b ->
                require(a.copy(stamp = b.stamp) == b) { "Reward request identity has conflicting immutable evidence." }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.REWARD_REDEMPTION, it.childId, it.id, it.stamp) }
        val rewardDecisions = union(local.rewardDecisions, incoming.rewardDecisions, { it.id }, { it.stamp },
            choose = { a, b ->
                require(a.copy(stamp = b.stamp) == b) { "Parent decision identity has conflicting immutable evidence." }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.REWARD_DECISION, it.childId, it.id, it.stamp) }
        val gardenCustomizations = union(local.gardenCustomizations, incoming.gardenCustomizations,
            { it.childId }, { it.stamp }, choose = { a, b ->
                require(a.stamp.updatedAtMillis != b.stamp.updatedAtMillis || a.copy(stamp = b.stamp) == b) {
                    "A garden update time identifies different customization payloads."
                }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.GARDEN_CUSTOMIZATION, it.childId, it.childId, it.stamp) }
        val audioReaders = union(local.audioReaders, incoming.audioReaders, { it.childId }, { it.stamp })
            .filter { it.childId in alive && visible(SyncRecordKind.CHILD_AUDIO_READER, it.childId, it.childId, it.stamp) }
        // An old client may know only child deletion. Apply that permanent privacy boundary to
        // the family-owned challenge aggregate without erasing another participant's records.
        val familyChallenges = when {
            local.familyChallenges == null -> incoming.familyChallenges
            incoming.familyChallenges == null -> local.familyChallenges
            else -> FamilyChallenges.merge(local.familyChallenges, incoming.familyChallenges)
        }?.let { ledger ->
            val relevant = ledger.invitations.map { it.childId }.toSet() + ledger.deletedChildren
            FamilyChallenges.forgetChildren(ledger, deadChildren.map(ChildId::parse).toSet().intersect(relevant))
        }
        // This final validation happens before the importer starts its transaction. Incoherent
        // journey evidence/order aborts rather than silently manufacturing completion.
        return FamilySnapshot(schemaVersion = maxOf(local.schemaVersion, incoming.schemaVersion),
            familyId = local.familyId, deviceId = local.deviceId,
            sequence = maxOf(local.sequence, incoming.sequence),
            createdAtMillis = maxOf(local.createdAtMillis, incoming.createdAtMillis),
            children = children, progress = progress, attempts = attempts, sessions = sessions,
            unlocks = unlocks, tombstones = tombstones, journeys = journeys, journeyItems = items,
            habits = habits, companions = companions, childSettings = childSettings,
            memorizationPlans = memorizationPlans, passageAttempts = passageAttempts,
            exerciseAttempts = exerciseAttempts, rewardDefinitions = rewardDefinitions, rewardGrants = rewardGrants,
            rewardRedemptions = rewardRedemptions, rewardDecisions = rewardDecisions,
            gardenCustomizations = gardenCustomizations, familyChallenges = familyChallenges, audioReaders = audioReaders).validate()
    }

    /** Caller must obtain explicit fresh authorization for this separate import action. */
    fun importForeign(local: FamilySnapshot, incoming: FamilySnapshot, approvedForeignImport: Boolean): FamilySnapshot {
        local.validate(); incoming.validate()
        require(approvedForeignImport) { "Explicit parent authorization is required for foreign-family import." }
        require(local.familyId != incoming.familyId) { "Use ordinary restore for this family." }
        fun owned(snapshot: FamilySnapshot) = snapshot.children.map { it.id }.toSet() +
            snapshot.tombstones.map { it.childId }.toSet()
        require(owned(local).intersect(owned(incoming)).isEmpty()) {
            "Unrelated families contain colliding child UUIDs; import is refused."
        }
        // Private participation/alias consent applies to its original family audience only.
        // An authorized educational-data import does not silently transfer that social consent.
        return merge(local, incoming.copy(familyId = local.familyId, familyChallenges = null))
    }

    private fun compareMutation(a: SyncStamp, b: SyncStamp): Int =
        a.updatedAtMillis.compareTo(b.updatedAtMillis).takeIf { it != 0 } ?: a.compareTo(b)

    /** Joins stored earned history, never event totals or a replayed review schedule. */
    private fun mergeGrantedProgress(a: BackupProgress, b: BackupProgress): BackupProgress {
        val comparison = a.updatedAtMillis.compareTo(b.updatedAtMillis).takeIf { it != 0 }
            ?: a.stamp.compareTo(b.stamp)
        if (comparison == 0) {
            // Reconciliation retains the latest care stamp. Reimporting the original branch
            // may therefore carry less earned history under that stamp, but may not alter
            // any care field, due time, algorithm or ownership/reference.
            fun careRevision(value: BackupProgress) = value.copy(
                status = if (value.status == MemorizationStatus.NEEDS_REVIEW.name) value.status else "EARNED_HISTORY",
                firstLearnedAtMillis = null, lastRecallAtMillis = null, lastReviewedAtMillis = null,
                successfulRecallCount = 0)
            require(careRevision(a) == careRevision(b) &&
                (a.successfulRecallCount > 0 || b.successfulRecallCount > 0 || a.status == b.status)) {
                "A progress care revision identifies different record payloads."
            }
        }
        val current = if (comparison >= 0) a else b
        val count = maxOf(a.successfulRecallCount, b.successfulRecallCount)
        val status = if (current.status == MemorizationStatus.NEEDS_REVIEW.name || count == 0) current.status else when {
            count >= 6 -> MemorizationStatus.MASTERED.name
            count >= 3 -> MemorizationStatus.STABLE.name
            else -> MemorizationStatus.MEMORIZED.name
        }
        return current.copy(status = status, successfulRecallCount = count,
            firstLearnedAtMillis = listOfNotNull(a.firstLearnedAtMillis, b.firstLearnedAtMillis).minOrNull(),
            lastRecallAtMillis = listOfNotNull(a.lastRecallAtMillis, b.lastRecallAtMillis).maxOrNull(),
            lastReviewedAtMillis = listOfNotNull(a.lastReviewedAtMillis, b.lastReviewedAtMillis).maxOrNull())
    }

    private fun <T> latest(a: T, b: T, aStamp: SyncStamp, bStamp: SyncStamp): T {
        val result = compareMutation(aStamp, bStamp)
        require(result != 0 || a == b) { "A revision identifies different record payloads." }
        return if (result >= 0) a else b
    }

    private fun <T> union(a: List<T>, b: List<T>, key: (T) -> String, stamp: (T) -> SyncStamp,
        choose: ((T, T) -> T)? = null): List<T> {
        val values = linkedMapOf<String, T>()
        (a + b).forEach { value ->
            val id = key(value)
            val prior = values[id]
            values[id] = if (prior == null) value else choose?.invoke(prior, value)
                ?: latest(prior, value, stamp(prior), stamp(value))
        }
        return values.entries.sortedBy { it.key }.map { it.value }
    }
}

/** The Android implementation obtains a fresh local snapshot and commits its merge atomically. */
interface FamilySyncStore {
    suspend fun snapshot(): FamilySnapshot
    suspend fun mergeAtomically(incoming: FamilySnapshot): FamilySnapshot
}
