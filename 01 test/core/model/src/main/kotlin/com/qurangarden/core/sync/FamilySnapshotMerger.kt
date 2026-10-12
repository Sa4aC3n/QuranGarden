package com.qurangarden.core.sync

/** Deterministic, idempotent snapshot union. Never adds recall counts or awards progress. */
object FamilySnapshotMerger {
    fun merge(local: FamilySnapshot, incoming: FamilySnapshot): FamilySnapshot {
        local.validate(); incoming.validate()
        require(local.familyId == incoming.familyId) { "Backup belongs to a different family." }
        val tombstones = union(local.tombstones, incoming.tombstones, ::tombstoneKey, { it.stamp })
        val deletionByKey = tombstones.associateBy(::tombstoneKey)
        // Child UUID deletion is permanent. A new profile must receive a new UUID.
        val deadChildren = tombstones.filter { it.kind == SyncRecordKind.CHILD }.map { it.childId }.toSet()
        fun visible(kind: SyncRecordKind, childId: String, key: String, stamp: SyncStamp): Boolean {
            if (childId in deadChildren) return false
            val deletion = deletionByKey["${kind.name}:$childId:$key"] ?: return true
            return compareMutation(stamp, deletion.stamp) > 0
        }
        val children = union(local.children, incoming.children, { it.id }, { it.stamp })
            .filter { visible(SyncRecordKind.CHILD, it.id, it.id, it.stamp) }
        val alive = children.map { it.id }.toSet()
        val progress = union(local.progress, incoming.progress,
            { progressKey(it.childId, it.surah, it.ayah) }, { it.stamp },
            choose = { a, b ->
                // A backup's Lamport clock cannot cause older progress to replace newer work.
                when {
                    a.updatedAtMillis > b.updatedAtMillis -> a
                    b.updatedAtMillis > a.updatedAtMillis -> b
                    else -> latest(a, b, a.stamp, b.stamp)
                }
            }).filter { it.childId in alive && visible(SyncRecordKind.PROGRESS, it.childId,
                progressKey(it.childId, it.surah, it.ayah), it.stamp) }
        val attempts = union(local.attempts, incoming.attempts, { it.eventId }, { it.stamp },
            choose = { a, b ->
                require(a.copy(stamp = b.stamp) == b) { "Recall event identifier has conflicting evidence." }
                latest(a, b, a.stamp, b.stamp)
            }).filter { it.childId in alive && visible(SyncRecordKind.ATTEMPT, it.childId, it.eventId, it.stamp) }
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
        // This final validation happens before the importer starts its transaction. Incoherent
        // journey evidence/order aborts rather than silently manufacturing completion.
        return FamilySnapshot(schemaVersion = maxOf(local.schemaVersion, incoming.schemaVersion),
            familyId = local.familyId, deviceId = local.deviceId,
            sequence = maxOf(local.sequence, incoming.sequence),
            createdAtMillis = maxOf(local.createdAtMillis, incoming.createdAtMillis),
            children = children, progress = progress, attempts = attempts, sessions = sessions,
            unlocks = unlocks, tombstones = tombstones, journeys = journeys, journeyItems = items,
            habits = habits, companions = companions, childSettings = childSettings,
            memorizationPlans = memorizationPlans).validate()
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
        return merge(local, incoming.copy(familyId = local.familyId))
    }

    private fun compareMutation(a: SyncStamp, b: SyncStamp): Int =
        a.updatedAtMillis.compareTo(b.updatedAtMillis).takeIf { it != 0 } ?: a.compareTo(b)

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
