package com.qurangarden.app.sync

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.readExerciseAyahs
import com.qurangarden.app.data.writeExerciseAyahs
import com.qurangarden.app.data.readRewardGrantKeys
import com.qurangarden.app.data.writeRewardGrantKeys
import com.qurangarden.app.data.FamilyChallengeRepository
import com.qurangarden.app.data.FamilyChallengeLedgerEntity
import com.qurangarden.core.journey.FamilyChallengeCodec
import com.qurangarden.app.journey.readJourneyPassageTargets
import com.qurangarden.app.journey.writeJourneyPassageTargets
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Full validated snapshot, with every relationship and revision applied in one Room transaction. */
class RoomFamilySyncStore(private val database: QuranGardenDatabase, private val catalog: QuranCatalog,
    private val isParentAuthorized: () -> Boolean) : FamilySyncStore {

    override suspend fun snapshot(): FamilySnapshot = withContext(Dispatchers.IO) {
        authorized()
        database.withTransaction {
            currentCoroutineContext().ensureActive()
            authorized()
            snapshotInside().validateCanonicalAyahs(catalog).also {
                currentCoroutineContext().ensureActive()
                authorized()
            }
        }
    }

    override suspend fun mergeAtomically(incoming: FamilySnapshot): FamilySnapshot = restore(incoming)

    suspend fun restore(incoming: FamilySnapshot, approvedForeignImport: Boolean = false,
        adoptForeignFamily: Boolean = false): FamilySnapshot = withContext(Dispatchers.IO) {
        authorized()
        incoming.validateCanonicalAyahs(catalog) // All parsing/ownership checks precede mutation.
        database.withTransaction {
            currentCoroutineContext().ensureActive()
            authorized()
            val local = snapshotInside().validateCanonicalAyahs(catalog)
            val merged = when {
                incoming.familyId == local.familyId -> {
                    require(!adoptForeignFamily)
                    FamilySnapshotMerger.merge(local, incoming)
                }
                adoptForeignFamily -> {
                    require(approvedForeignImport && local.children.isEmpty() && local.tombstones.isEmpty()) {
                        "Only a pristine family can explicitly adopt another device's family identity."
                    }
                    FamilySnapshotMerger.merge(local.copy(familyId = incoming.familyId), incoming)
                }
                else -> FamilySnapshotMerger.importForeign(local, incoming, approvedForeignImport)
            }.validateCanonicalAyahs(catalog)
            authorized()
            applyInside(merged)
            currentCoroutineContext().ensureActive()
            authorized() // Expiry/revocation before commit rolls back the complete import.
            merged
        }
    }

    private fun authorized() {
        check(isParentAuthorized()) { "Fresh parent authorization is required for backup and restoration." }
    }

    private fun snapshotInside(): FamilySnapshot {
        val sql = database.openHelper.writableDatabase
        SyncSchema.initialize(sql) // Also supports test builders without an Android callback.
        val familyChallenges = FamilyChallengeRepository(database, database.familyChallengeDao()).snapshotLedgerInside()
        val identity = database.syncDao().identity()
        val revisions = database.syncDao().revisions().associateBy { "${it.kind}:${it.childId}:${it.recordKey}" }
        fun stamp(kind: SyncRecordKind, childId: String, key: String): SyncStamp {
            val record = checkNotNull(revisions["${kind.name}:$childId:$key"]) { "Owned row has no durable sync revision." }
            check(!record.deleted) { "Live row contradicts its deletion revision." }
            return SyncStamp(record.counter, record.deviceId, record.updatedAtMillis)
        }
        val children = sql.rows("child_profiles", FamilySnapshot.MAX_CHILDREN) { c ->
            val id = c.text("id")
            BackupChild(id, c.text("name"), c.text("ageBand"), c.long("createdAtMillis"), c.int("dailyAyahs"),
                stamp(SyncRecordKind.CHILD, id, id))
        }
        val progress = sql.rows("ayah_progress") { c ->
            val id = c.text("childId"); val surah = c.int("surah"); val ayah = c.int("ayah")
            BackupProgress(id, surah, ayah, c.text("status"), c.optionalLong("firstLearnedAtMillis"),
                c.optionalLong("lastRecallAtMillis"), c.optionalLong("lastReviewedAtMillis"),
                c.int("successfulRecallCount"), c.int("recentFailureCount"), c.double("difficultyScore"),
                c.optionalLong("nextReviewAtMillis"), c.long("updatedAtMillis"), c.int("reviewAlgorithmVersion"),
                stamp(SyncRecordKind.PROGRESS, id, progressKey(id, surah, ayah)))
        }
        val attempts = sql.rows("recall_attempts") { c ->
            val id = c.text("childId"); val event = c.text("eventId")
            BackupAttempt(event, id, c.int("surah"), c.int("ayah"), c.bool("recalledWithoutText"),
                c.bool("connectedRecall"), c.bool("parentConfirmed"), c.long("occurredAtMillis"),
                stamp(SyncRecordKind.ATTEMPT, id, event))
        }
        val passageAttempts = sql.rows("passage_attempts") { c ->
            val id = c.text("childId"); val event = c.text("eventId")
            BackupPassageAttempt(event, id, c.text("kind"), c.int("surah"), c.int("startAyah"),
                c.int("endAyah"), c.int("anchorAyah"), c.bool("hiddenText"), c.bool("continuous"),
                c.bool("assisted"), c.bool("succeeded"), c.bool("parentConfirmed"), c.long("occurredAtMillis"),
                stamp(SyncRecordKind.PASSAGE_ATTEMPT, id, event))
        }
        val exerciseAttempts = sql.rows("exercise_attempts", FamilySnapshot.MAX_EXERCISE_ATTEMPTS) { c ->
            val id = c.text("childId"); val event = c.text("exerciseId")
            BackupExerciseAttempt(event, id, c.text("sessionId"), c.text("kind"), c.int("surah"),
                c.int("startAyah"), c.int("endAyah"), c.int("correctItems"), c.int("totalItems"),
                c.bool("assisted"), c.bool("selfReported"), c.bool("audioRequested"), c.optionalText("selectedChoiceId"),
                readExerciseAyahs(c.text("orderedAyahs")), c.long("occurredAtMillis"),
                stamp(SyncRecordKind.EXERCISE_ATTEMPT, id, event))
        }
        val sessions = sql.rows("session_state", FamilySnapshot.MAX_CHILDREN) { c ->
            val id = c.text("childId")
            BackupSession(id, c.int("surah"), c.int("rangeStart"), c.int("rangeEnd"), c.text("step"),
                c.int("repeatIndex"), c.bool("recallSuccess"), c.bool("linked"), c.bool("parentConfirmed"),
                c.long("startedAtMillis"), c.optionalLong("completedAtMillis"), c.bool("textRevealed"),
                stamp(SyncRecordKind.SESSION, id, id))
        }
        val unlocks = sql.rows("garden_unlocks") { c ->
            val id = c.text("childId"); val rule = c.text("ruleId")
            BackupUnlock(id, rule, c.text("eventId"), stamp(SyncRecordKind.UNLOCK, id, "$id:$rule"))
        }
        val journeys = sql.rows("daily_journeys") { c ->
            val id = c.text("childId"); val date = c.text("localDate"); val type = c.text("journeyType")
            BackupJourney(id, date, type, c.text("zoneId"), c.long("generatedAtMillis"), c.bool("reviewOnly"),
                c.int("generationAlgorithmVersion"), c.int("reviewAlgorithmVersion"), c.optionalLong("completedAtMillis"),
                stamp(SyncRecordKind.JOURNEY, id, journeyKey(id, date, type)))
        }
        val journeyItems = sql.rows("daily_journey_items") { c ->
            val id = c.text("childId"); val date = c.text("localDate"); val type = c.text("journeyType"); val index = c.int("stepIndex")
            BackupJourneyItem(id, date, type, index, c.text("kind"), readAyahs(c.text("targetAyahs"), PassageRecallTarget.MAX_PASSAGE_AYAH_COUNT), c.text("status"),
                c.optionalText("unavailableReason"), c.optionalText("contentId"), c.optionalLong("completedAtMillis"),
                readIds(c.text("evidenceEventIds")), stamp(SyncRecordKind.JOURNEY_ITEM, id, "${journeyKey(id, date, type)}:$index"),
                readJourneyPassageTargets(c.text("passageRecallTargets")))
        }
        val habits = sql.rows("habit_anchors") { c ->
            val id = c.text("childId"); val key = c.text("id")
            BackupHabit(id, key, c.text("anchorType"), c.text("labelAr"), c.text("labelEn"), c.optionalInt("clockMinutes"),
                c.bool("enabled"), c.text("journeyType"), stamp(SyncRecordKind.HABIT, id, "$id:$key"))
        }
        val companions = sql.rows("companion_state", FamilySnapshot.MAX_CHILDREN) { c ->
            val id = c.text("childId")
            BackupCompanion(id, c.text("mode"), readAyahs(c.text("ayahs")), c.int("repeatCount"), c.int("currentAyahIndex"),
                c.int("currentRepeatIndex"), stamp(SyncRecordKind.COMPANION, id, id))
        }
        val childSettings = sql.rows("child_settings", FamilySnapshot.MAX_CHILDREN) { c ->
            val id = c.text("childId")
            val revision = stamp(SyncRecordKind.CHILD_SETTINGS, id, id)
            check(revision.updatedAtMillis == c.long("updatedAtMillis")) { "Settings revision time disagrees." }
            BackupChildSettings(id, c.optionalText("uiLanguageTag"), c.optionalText("avatarRef"), revision)
        }
        val memorizationPlans = sql.rows("memorization_plans", FamilySnapshot.MAX_CHILDREN) { c ->
            val id = c.text("childId")
            val revision = stamp(SyncRecordKind.MEMORIZATION_PLAN, id, id)
            check(revision.updatedAtMillis == c.long("updatedAtMillis")) { "Plan revision time disagrees." }
            BackupMemorizationPlan(id, c.int("surah"), c.int("startAyah"), c.int("endAyah"),
                c.int("memorizationDaysMask"), c.int("reviewDaysMask"), c.optionalInt("weeklyTargetAyahs"),
                c.int("planAlgorithmVersion"), revision)
        }
        val rewardDefinitions = sql.rows("parent_reward_definitions") { c ->
            val child = c.text("childId"); val id = c.text("id")
            val revision = stamp(SyncRecordKind.REWARD_DEFINITION, child, id)
            check(revision.updatedAtMillis == c.long("updatedAtMillis"))
            BackupRewardDefinition(id, child, c.text("kind"), c.text("title"), c.int("costStars"), c.bool("active"), revision)
        }
        val rewardGrants = sql.rows("parent_reward_grants") { c ->
            val child = c.text("childId"); val key = c.text("grantKey")
            BackupRewardGrant(key, child, c.text("recallEventId"), c.int("surah"), c.int("ayah"),
                c.int("reviewAlgorithmVersion"), c.int("creditedRecallCount"), c.long("occurredAtMillis"),
                stamp(SyncRecordKind.REWARD_GRANT, child, key))
        }
        var claimCount = 0
        val rewardRedemptions = sql.rows("parent_reward_redemptions") { c ->
            val child = c.text("childId"); val id = c.text("id")
            val keys = readRewardGrantKeys(c.text("grantKeys")).sorted()
            require(claimCount <= FamilySnapshot.MAX_RECORDS - keys.size); claimCount += keys.size
            BackupRewardRedemption(id, child, c.text("rewardId"), c.text("kind"), c.text("title"),
                c.int("costStars"), keys, c.long("requestedAtMillis"), stamp(SyncRecordKind.REWARD_REDEMPTION, child, id))
        }
        val rewardDecisions = sql.rows("parent_reward_decisions") { c ->
            val child = c.text("childId"); val id = c.text("id")
            BackupRewardDecision(id, child, c.text("redemptionId"), c.text("kind"), c.long("occurredAtMillis"),
                c.optionalText("approvalId"), stamp(SyncRecordKind.REWARD_DECISION, child, id))
        }
        val gardenCustomizations = sql.rows("garden_customizations", FamilySnapshot.MAX_CHILDREN) { c ->
            val child = c.text("childId"); val revision = stamp(SyncRecordKind.GARDEN_CUSTOMIZATION, child, child)
            check(revision.updatedAtMillis == c.long("updatedAtMillis"))
            BackupGardenCustomization(child, c.optionalText("selectedRuleId"), revision)
        }
        val audioReaders = sql.rows("child_audio_readers", FamilySnapshot.MAX_CHILDREN) { c ->
            val child = c.text("childId"); val revision = stamp(SyncRecordKind.CHILD_AUDIO_READER, child, child)
            check(revision.updatedAtMillis == c.long("updatedAtMillis")) { "Reader choice revision time disagrees." }
            BackupAudioReader(child, c.text("readerRef"), revision)
        }
        val tombstones = revisions.values.filter { it.deleted }.map {
            SyncTombstone(SyncRecordKind.valueOf(it.kind), it.childId, it.recordKey,
                SyncStamp(it.counter, it.deviceId, it.updatedAtMillis))
        }.sortedBy(::tombstoneKey)
        return FamilySnapshot(schemaVersion = FamilySnapshot.CURRENT_SCHEMA_VERSION, familyId = identity.familyId, deviceId = identity.deviceId, sequence = identity.sequence,
            createdAtMillis = System.currentTimeMillis(), children = children, progress = progress, attempts = attempts,
            sessions = sessions, unlocks = unlocks, tombstones = tombstones, journeys = journeys,
            journeyItems = journeyItems, habits = habits, companions = companions,
            childSettings = childSettings, memorizationPlans = memorizationPlans, passageAttempts = passageAttempts,
            exerciseAttempts = exerciseAttempts, rewardDefinitions = rewardDefinitions,
            rewardGrants = rewardGrants, rewardRedemptions = rewardRedemptions,
            rewardDecisions = rewardDecisions, gardenCustomizations = gardenCustomizations,
            familyChallenges = familyChallenges, audioReaders = audioReaders)
    }

    private fun applyInside(value: FamilySnapshot) {
        val sql = database.openHelper.writableDatabase
        val identity = database.syncDao().identity()
        identity.familyId = value.familyId; identity.sequence = value.sequence; identity.suppressTracking = true
        database.syncDao().upsertIdentity(identity)
        database.familyChallengeDao().deleteOtherFamilies(value.familyId)
        value.familyChallenges?.let { ledger ->
            database.familyChallengeDao().upsert(FamilyChallengeLedgerEntity().also {
                it.familyId = value.familyId; it.ledger = FamilyChallengeCodec.encode(ledger)
            })
        }
        // Only merged, active tombstones delete rows; a stale deletion cannot erase a newer row.
        val live = mutableSetOf<String>()
        fun revision(kind: SyncRecordKind, id: String, key: String, stamp: SyncStamp) {
            live += "${kind.name}:$id:$key"
            database.syncDao().upsertRevision(SyncRevisionEntity().also {
                it.kind = kind.name; it.childId = id; it.recordKey = key; it.counter = stamp.counter
                it.deviceId = stamp.deviceId; it.updatedAtMillis = stamp.updatedAtMillis; it.deleted = false
            })
        }
        value.children.forEach { c ->
            sql.upsert("child_profiles", listOf("id"), mapOf("id" to c.id, "name" to c.name, "ageBand" to c.ageBand,
                "createdAtMillis" to c.createdAtMillis, "updatedAtMillis" to c.stamp.updatedAtMillis, "dailyAyahs" to c.dailyAyahs))
            revision(SyncRecordKind.CHILD, c.id, c.id, c.stamp)
        }
        value.childSettings.forEach { s ->
            sql.upsert("child_settings", listOf("childId"), mapOf("childId" to s.childId,
                "uiLanguageTag" to s.uiLanguageTag, "avatarRef" to s.avatarRef,
                "updatedAtMillis" to s.stamp.updatedAtMillis))
            revision(SyncRecordKind.CHILD_SETTINGS, s.childId, s.childId, s.stamp)
        }
        value.memorizationPlans.forEach { p ->
            sql.upsert("memorization_plans", listOf("childId"), mapOf("childId" to p.childId,
                "surah" to p.surah, "startAyah" to p.startAyah, "endAyah" to p.endAyah,
                "memorizationDaysMask" to p.memorizationDaysMask, "reviewDaysMask" to p.reviewDaysMask,
                "weeklyTargetAyahs" to p.weeklyTargetAyahs, "planAlgorithmVersion" to p.planAlgorithmVersion,
                "updatedAtMillis" to p.stamp.updatedAtMillis))
            revision(SyncRecordKind.MEMORIZATION_PLAN, p.childId, p.childId, p.stamp)
        }
        value.progress.forEach { p ->
            sql.upsert("ayah_progress", listOf("childId", "surah", "ayah"), mapOf("childId" to p.childId,
                "surah" to p.surah, "ayah" to p.ayah, "status" to p.status, "firstLearnedAtMillis" to p.firstLearnedAtMillis,
                "lastRecallAtMillis" to p.lastRecallAtMillis, "lastReviewedAtMillis" to p.lastReviewedAtMillis,
                "successfulRecallCount" to p.successfulRecallCount, "recentFailureCount" to p.recentFailureCount,
                "difficultyScore" to p.difficultyScore, "nextReviewAtMillis" to p.nextReviewAtMillis,
                "updatedAtMillis" to p.updatedAtMillis, "reviewAlgorithmVersion" to p.reviewAlgorithmVersion))
            revision(SyncRecordKind.PROGRESS, p.childId, progressKey(p.childId, p.surah, p.ayah), p.stamp)
        }
        value.attempts.forEach { a ->
            sql.upsert("recall_attempts", listOf("eventId"), mapOf("eventId" to a.eventId, "childId" to a.childId,
                "surah" to a.surah, "ayah" to a.ayah, "recalledWithoutText" to a.recalledWithoutText,
                "connectedRecall" to a.connectedRecall, "parentConfirmed" to a.parentConfirmed, "occurredAtMillis" to a.occurredAtMillis))
            revision(SyncRecordKind.ATTEMPT, a.childId, a.eventId, a.stamp)
        }
        value.passageAttempts.forEach { a ->
            sql.upsert("passage_attempts", listOf("eventId"), mapOf("eventId" to a.eventId,
                "childId" to a.childId, "kind" to a.kind, "surah" to a.surah,
                "startAyah" to a.startAyah, "endAyah" to a.endAyah, "anchorAyah" to a.anchorAyah,
                "hiddenText" to a.hiddenText, "continuous" to a.continuous, "assisted" to a.assisted,
                "succeeded" to a.succeeded, "parentConfirmed" to a.parentConfirmed,
                "occurredAtMillis" to a.occurredAtMillis))
            revision(SyncRecordKind.PASSAGE_ATTEMPT, a.childId, a.eventId, a.stamp)
        }
        value.exerciseAttempts.forEach { a ->
            sql.upsert("exercise_attempts", listOf("exerciseId"), mapOf("exerciseId" to a.exerciseId,
                "childId" to a.childId, "sessionId" to a.sessionId, "kind" to a.kind, "surah" to a.surah,
                "startAyah" to a.startAyah, "endAyah" to a.endAyah, "correctItems" to a.correctItems,
                "totalItems" to a.totalItems, "assisted" to a.assisted, "selfReported" to a.selfReported,
                "audioRequested" to a.audioRequested, "selectedChoiceId" to a.selectedChoiceId,
                "orderedAyahs" to writeExerciseAyahs(a.orderedAyahs), "occurredAtMillis" to a.occurredAtMillis))
            revision(SyncRecordKind.EXERCISE_ATTEMPT, a.childId, a.exerciseId, a.stamp)
        }
        value.sessions.forEach { s ->
            sql.upsert("session_state", listOf("childId"), mapOf("childId" to s.childId, "surah" to s.surah,
                "rangeStart" to s.rangeStart, "rangeEnd" to s.rangeEnd, "step" to s.step, "repeatIndex" to s.repeatIndex,
                "recallSuccess" to s.recallSuccess, "linked" to s.linked, "parentConfirmed" to s.parentConfirmed,
                "startedAtMillis" to s.startedAtMillis, "completedAtMillis" to s.completedAtMillis, "textRevealed" to s.textRevealed))
            revision(SyncRecordKind.SESSION, s.childId, s.childId, s.stamp)
        }
        value.unlocks.forEach { u ->
            sql.upsert("garden_unlocks", listOf("childId", "ruleId"), mapOf("childId" to u.childId, "ruleId" to u.ruleId, "eventId" to u.eventId))
            revision(SyncRecordKind.UNLOCK, u.childId, "${u.childId}:${u.ruleId}", u.stamp)
        }
        value.journeys.forEach { j ->
            sql.upsert("daily_journeys", listOf("childId", "localDate", "journeyType"), mapOf("childId" to j.childId,
                "localDate" to j.localDate, "journeyType" to j.journeyType, "zoneId" to j.zoneId, "generatedAtMillis" to j.generatedAtMillis,
                "reviewOnly" to j.reviewOnly, "generationAlgorithmVersion" to j.generationAlgorithmVersion,
                "reviewAlgorithmVersion" to j.reviewAlgorithmVersion, "completedAtMillis" to j.completedAtMillis))
            revision(SyncRecordKind.JOURNEY, j.childId, journeyKey(j.childId, j.localDate, j.journeyType), j.stamp)
        }
        value.journeyItems.forEach { j ->
            sql.upsert("daily_journey_items", listOf("childId", "localDate", "journeyType", "stepIndex"), mapOf(
                "childId" to j.childId, "localDate" to j.localDate, "journeyType" to j.journeyType, "stepIndex" to j.stepIndex,
                "kind" to j.kind, "targetAyahs" to writeAyahs(j.targetAyahs), "status" to j.status,
                "unavailableReason" to j.unavailableReason, "contentId" to j.contentId, "completedAtMillis" to j.completedAtMillis,
                "evidenceEventIds" to JSONArray(j.evidenceEventIds).toString(),
                "passageRecallTargets" to writeJourneyPassageTargets(j.passageRecallTargets)))
            revision(SyncRecordKind.JOURNEY_ITEM, j.childId, "${journeyKey(j.childId, j.localDate, j.journeyType)}:${j.stepIndex}", j.stamp)
        }
        value.habits.forEach { h ->
            sql.upsert("habit_anchors", listOf("childId", "id"), mapOf("childId" to h.childId, "id" to h.id,
                "anchorType" to h.anchorType, "labelAr" to h.labelAr, "labelEn" to h.labelEn, "clockMinutes" to h.clockMinutes,
                "enabled" to h.enabled, "journeyType" to h.journeyType))
            revision(SyncRecordKind.HABIT, h.childId, "${h.childId}:${h.id}", h.stamp)
        }
        value.companions.forEach { c ->
            sql.upsert("companion_state", listOf("childId"), mapOf("childId" to c.childId, "mode" to c.mode,
                "ayahs" to writeAyahs(c.ayahs), "repeatCount" to c.repeatCount, "currentAyahIndex" to c.currentAyahIndex,
                "currentRepeatIndex" to c.currentRepeatIndex))
            revision(SyncRecordKind.COMPANION, c.childId, c.childId, c.stamp)
        }
        value.rewardDefinitions.forEach { r ->
            sql.upsert("parent_reward_definitions", listOf("id"), mapOf("id" to r.id, "childId" to r.childId,
                "kind" to r.kind, "title" to r.title, "costStars" to r.costStars, "active" to r.active,
                "updatedAtMillis" to r.stamp.updatedAtMillis))
            revision(SyncRecordKind.REWARD_DEFINITION, r.childId, r.id, r.stamp)
        }
        value.rewardGrants.forEach { r ->
            sql.upsert("parent_reward_grants", listOf("grantKey"), mapOf("grantKey" to r.grantKey,
                "childId" to r.childId, "recallEventId" to r.recallEventId, "surah" to r.surah, "ayah" to r.ayah,
                "reviewAlgorithmVersion" to r.reviewAlgorithmVersion, "creditedRecallCount" to r.creditedRecallCount,
                "occurredAtMillis" to r.occurredAtMillis))
            revision(SyncRecordKind.REWARD_GRANT, r.childId, r.grantKey, r.stamp)
        }
        value.rewardRedemptions.forEach { r ->
            sql.upsert("parent_reward_redemptions", listOf("id"), mapOf("id" to r.id, "childId" to r.childId,
                "rewardId" to r.rewardId, "kind" to r.kind, "title" to r.title, "costStars" to r.costStars,
                "grantKeys" to writeRewardGrantKeys(r.grantKeys.toSet()), "requestedAtMillis" to r.requestedAtMillis))
            revision(SyncRecordKind.REWARD_REDEMPTION, r.childId, r.id, r.stamp)
        }
        value.rewardDecisions.forEach { r ->
            sql.upsert("parent_reward_decisions", listOf("id"), mapOf("id" to r.id, "childId" to r.childId,
                "redemptionId" to r.redemptionId, "kind" to r.kind, "occurredAtMillis" to r.occurredAtMillis,
                "approvalId" to r.approvalId))
            revision(SyncRecordKind.REWARD_DECISION, r.childId, r.id, r.stamp)
        }
        value.gardenCustomizations.forEach { r ->
            sql.upsert("garden_customizations", listOf("childId"), mapOf("childId" to r.childId,
                "selectedRuleId" to r.selectedRuleId, "updatedAtMillis" to r.stamp.updatedAtMillis))
            revision(SyncRecordKind.GARDEN_CUSTOMIZATION, r.childId, r.childId, r.stamp)
        }
        value.audioReaders.forEach { r ->
            sql.upsert("child_audio_readers", listOf("childId"), mapOf("childId" to r.childId,
                "readerRef" to r.readerRef, "updatedAtMillis" to r.stamp.updatedAtMillis))
            revision(SyncRecordKind.CHILD_AUDIO_READER, r.childId, r.childId, r.stamp)
        }
        value.tombstones.forEach { t ->
            if (tombstoneKey(t) !in live) deleteTombstone(sql, t)
            // Preserve even superseded ordinary tombstones in the portable merge history. SQL
            // stores the current live revision when newer work supersedes a non-child deletion.
            if (tombstoneKey(t) !in live) database.syncDao().upsertRevision(SyncRevisionEntity().also {
                it.kind = t.kind.name; it.childId = t.childId; it.recordKey = t.recordKey
                it.counter = t.stamp.counter; it.deviceId = t.stamp.deviceId; it.updatedAtMillis = t.stamp.updatedAtMillis; it.deleted = true
            })
        }
        identity.suppressTracking = false
        database.syncDao().upsertIdentity(identity)
    }

    private fun deleteTombstone(sql: SupportSQLiteDatabase, t: SyncTombstone) {
        val (table, expression) = when (t.kind) {
            SyncRecordKind.CHILD -> "child_profiles" to "id"
            SyncRecordKind.PROGRESS -> "ayah_progress" to "childId || ':' || surah || ':' || ayah"
            SyncRecordKind.ATTEMPT -> "recall_attempts" to "eventId"
            SyncRecordKind.SESSION -> "session_state" to "childId"
            SyncRecordKind.UNLOCK -> "garden_unlocks" to "childId || ':' || ruleId"
            SyncRecordKind.JOURNEY -> "daily_journeys" to "childId || ':' || localDate || ':' || journeyType"
            SyncRecordKind.JOURNEY_ITEM -> "daily_journey_items" to "childId || ':' || localDate || ':' || journeyType || ':' || stepIndex"
            SyncRecordKind.HABIT -> "habit_anchors" to "childId || ':' || id"
            SyncRecordKind.COMPANION -> "companion_state" to "childId"
            SyncRecordKind.CHILD_SETTINGS -> "child_settings" to "childId"
            SyncRecordKind.MEMORIZATION_PLAN -> "memorization_plans" to "childId"
            SyncRecordKind.PASSAGE_ATTEMPT -> "passage_attempts" to "eventId"
            SyncRecordKind.EXERCISE_ATTEMPT -> "exercise_attempts" to "exerciseId"
            SyncRecordKind.REWARD_DEFINITION -> "parent_reward_definitions" to "id"
            SyncRecordKind.REWARD_GRANT -> "parent_reward_grants" to "grantKey"
            SyncRecordKind.REWARD_REDEMPTION -> "parent_reward_redemptions" to "id"
            SyncRecordKind.REWARD_DECISION -> "parent_reward_decisions" to "id"
            SyncRecordKind.GARDEN_CUSTOMIZATION -> "garden_customizations" to "childId"
            SyncRecordKind.CHILD_AUDIO_READER -> "child_audio_readers" to "childId"
        }
        val ownerColumn = if (t.kind == SyncRecordKind.CHILD) "id" else "childId"
        sql.delete(table, "$ownerColumn = ? AND ($expression) = ?", arrayOf(t.childId, t.recordKey))
    }
}

private fun <T> SupportSQLiteDatabase.rows(table: String, max: Int = FamilySnapshot.MAX_RECORDS,
    read: (Cursor) -> T): List<T> = query("SELECT * FROM $table").use { cursor ->
    val records = mutableListOf<T>()
    while (cursor.moveToNext()) { require(records.size < max); records += read(cursor) }
    records
}
private fun Cursor.text(column: String) = getString(getColumnIndexOrThrow(column))
private fun Cursor.optionalText(column: String): String? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getString(it) }
private fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))
private fun Cursor.int(column: String) = long(column).also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) }.toInt()
private fun Cursor.optionalLong(column: String): Long? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getLong(it) }
private fun Cursor.optionalInt(column: String): Int? = optionalLong(column)?.also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) }?.toInt()
private fun Cursor.double(column: String) = getDouble(getColumnIndexOrThrow(column))
private fun Cursor.bool(column: String) = int(column).also { require(it in 0..1) } == 1
private fun readAyahs(serialized: String, maximum: Int = 20): List<AyahKey> {
    require(serialized.length <= if (maximum == PassageRecallTarget.MAX_PASSAGE_AYAH_COUNT) 32768 else 4096)
    val array = JSONArray(serialized); require(array.length() <= maximum)
    return List(array.length()) { i -> array.getJSONArray(i).also { require(it.length() == 2) }.let { AyahKey(it.getInt(0), it.getInt(1)) } }
}
private fun writeAyahs(values: List<AyahKey>) = JSONArray().apply {
    values.forEach { put(JSONArray().put(it.surah).put(it.ayah)) }
}.toString()
private fun readIds(serialized: String): List<String> {
    require(serialized.length <= 4096)
    val array = JSONArray(serialized); require(array.length() <= 20)
    return List(array.length()) { array.getString(it).also { value -> require(value.length <= 128) } }
}
private fun SupportSQLiteDatabase.upsert(table: String, keys: List<String>, values: Map<String, Any?>) {
    val content = ContentValues().apply { values.forEach { (key, value) ->
        when (value) {
            null -> putNull(key); is String -> put(key, value); is Boolean -> put(key, if (value) 1 else 0)
            is Int -> put(key, value); is Long -> put(key, value); is Double -> put(key, value)
            else -> error("Unsupported owned-data value.")
        }
    } }
    val arguments = keys.map { checkNotNull(values[it]) }.toTypedArray()
    val changed = update(table, SQLiteDatabase.CONFLICT_ABORT, content,
        keys.joinToString(" AND ") { "$it = ?" }, arguments)
    if (changed == 0) insert(table, SQLiteDatabase.CONFLICT_ABORT, content)
}
