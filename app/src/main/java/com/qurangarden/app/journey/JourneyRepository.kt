package com.qurangarden.app.journey

import androidx.room.withTransaction
import com.qurangarden.app.data.ProgressEntity
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.toEvidence
import com.qurangarden.app.data.toPlan
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.CompanionSession
import com.qurangarden.core.journey.CompanionState
import com.qurangarden.core.journey.DailyJourney
import com.qurangarden.core.journey.HabitAnchor
import com.qurangarden.core.journey.HabitAnchorType
import com.qurangarden.core.journey.JourneyContentAvailability
import com.qurangarden.core.journey.JourneyGenerator
import com.qurangarden.core.journey.JourneyItem
import com.qurangarden.core.journey.JourneyItemStatus
import com.qurangarden.core.journey.JourneyKey
import com.qurangarden.core.journey.JourneyStepKind
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.journey.JourneyUnavailableReason
import com.qurangarden.core.journey.PassageJourneyRequirements
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageCareQueue
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.MemorizationStatus
import com.qurangarden.core.quran.QuranCatalog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import org.json.JSONArray

/**
 * The same authoritative Room database owns the plan, item cursor and preferences.
 * This store grants no parent authorization and writes no memorization/mastery progress.
 */
class JourneyRepository(
    private val database: QuranGardenDatabase,
    private val clock: Clock = Clock.systemUTC(),
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val parentIsAuthorized: () -> Boolean = { true },
    private val catalogProvider: () -> QuranCatalog? = { null },
) {
    private val dao = database.journeyDao()

    suspend fun today(
        childId: String,
        type: JourneyType,
        proposedNewAyahs: List<AyahKey> = emptyList(),
        content: JourneyContentAvailability = JourneyContentAvailability(),
        backlogThreshold: Int = JourneyGenerator.DEFAULT_BACKLOG_THRESHOLD,
    ): DailyJourney = withContext(Dispatchers.IO) {
        val child = ChildId.parse(childId)
        val now = clock.instant()
        val key = JourneyKey(child, now.atZone(zoneId).toLocalDate(), type)
        database.withTransaction {
            val existing = read(key)
            if (existing != null && !existing.isUntouchedEmptyEvening()) {
                val filled = fillUnstartedEveningTargets(existing, now, proposedNewAyahs, content, backlogThreshold)
                if (filled != null) {
                    dao.deleteJourney(childId, key.localDate.toString(), type.name)
                    dao.insertJourney(filled.entity())
                    dao.insertItems(filled.items.map { it.entity(key) })
                    return@withTransaction checkNotNull(read(key))
                }
                val available = existing.withAvailableSourceCards(content)
                available.items.zip(existing.items).forEach { (updated, previous) ->
                    if (updated != previous) dao.upsertItem(updated.entity(key))
                }
                return@withTransaction available
            }
            val generated = generate(key, now, proposedNewAyahs, content, backlogThreshold)
            // A targetless evening is a preview, not a completed daily activity. An empty plan
            // saved by an older build can be replaced only while every block is unavailable.
            if (generated.isUntouchedEmptyEvening()) return@withTransaction generated
            if (existing != null) dao.deleteJourney(childId, key.localDate.toString(), type.name)
            val inserted = dao.insertJourney(generated.entity())
            if (inserted != -1L) dao.insertItems(generated.items.map { it.entity(key) })
            checkNotNull(read(key)) { "Daily journey could not be persisted." }
        }
    }

    /** Show current evening targets without freezing the plan before its first activity. */
    suspend fun previewToday(
        childId: String,
        type: JourneyType,
        proposedNewAyahs: List<AyahKey> = emptyList(),
        content: JourneyContentAvailability = JourneyContentAvailability(),
        backlogThreshold: Int = JourneyGenerator.DEFAULT_BACKLOG_THRESHOLD,
    ): DailyJourney = withContext(Dispatchers.IO) {
        val now = clock.instant()
        val key = JourneyKey(ChildId.parse(childId), now.atZone(zoneId).toLocalDate(), type)
        database.withTransaction {
            val existing = read(key)
            if (existing != null && !existing.isUntouchedEmptyEvening())
                fillUnstartedEveningTargets(existing, now, proposedNewAyahs, content, backlogThreshold)
                    ?: existing.withAvailableSourceCards(content)
            else generate(key, now, proposedNewAyahs, content, backlogThreshold)
        }
    }

    /** An available closing card alone must not freeze empty learning targets before morning. */
    private fun fillUnstartedEveningTargets(existing: DailyJourney, now: Instant,
        proposedNewAyahs: List<AyahKey>, content: JourneyContentAvailability,
        backlogThreshold: Int): DailyJourney? {
        if (existing.key.type != JourneyType.EVENING || existing.completedAt != null ||
            existing.completedCount != 0 || existing.items.any { it.targetAyahs.isNotEmpty() } ||
            existing.items.any { it.kind != JourneyStepKind.CLOSING_CARD && it.status != JourneyItemStatus.UNAVAILABLE })
            return null
        val closing = existing.items.singleOrNull { it.kind == JourneyStepKind.CLOSING_CARD } ?: return null
        if (closing.status != JourneyItemStatus.PENDING || closing.contentId == null) return null
        val generated = generate(existing.key, now, proposedNewAyahs,
            content.copy(closingCardId = closing.contentId), backlogThreshold)
        return if (generated.items.any { it.targetAyahs.isNotEmpty() })
            generated.copy(generatedAt = existing.generatedAt) else null
    }

    /**
     * A newly admitted library may fill a missing source card, without regenerating learning
     * targets or reopening a finished day. Before any activity, the opening card may become
     * current; after an activity, admission never moves the child behind the current cursor.
     * An existing source binding is immutable, including pending and completed cards.
     */
    private fun DailyJourney.withAvailableSourceCards(content: JourneyContentAvailability): DailyJourney {
        if (completedAt != null) return this
        val cursor = currentItem?.index ?: return this
        val firstEligibleIndex = if (completedCount == 0) 0 else cursor
        val available = items.map { item ->
            val contentId = when (item.kind) {
                JourneyStepKind.WHY_CARD -> content.whyCardId
                JourneyStepKind.CLOSING_CARD -> content.closingCardId
                else -> null
            }
            if (item.index >= firstEligibleIndex && item.status == JourneyItemStatus.UNAVAILABLE &&
                item.unavailableReason == JourneyUnavailableReason.SOURCE_UNAVAILABLE &&
                item.contentId == null && contentId != null) {
                item.copy(status = JourneyItemStatus.PENDING, unavailableReason = null, contentId = contentId)
            } else item
        }
        return if (available == items) this else copy(items = available)
    }

    private fun generate(key: JourneyKey, now: Instant, proposedNewAyahs: List<AyahKey>,
        content: JourneyContentAvailability, backlogThreshold: Int): DailyJourney {
        val childId = key.childId.toString()
        val profile = checkNotNull(database.dao().getChild(childId)) { "Child no longer exists." }
        val progress = database.dao().listProgress(childId).map { it.progress() }
        val passageRows = database.passageRecallDao().list(childId)
        val catalog = catalogProvider()
        val passageCare = if (passageRows.isEmpty()) emptyList() else PassageCareQueue.recommendations(
            key.childId, passageRows.map { it.toEvidence() },
            checkNotNull(catalog) { "Passage care requires the canonical Quran catalog." }, now)
        val plan = database.childProfilePlanDao().getPlan(childId)?.toPlan()
        val proposed = if (plan == null) proposedNewAyahs else plan.proposedNewAyahs(
            checkNotNull(catalog) { "A stored plan requires the canonical Quran catalog." },
            progress, key.localDate, profile.dailyAyahs,
        )
        val generated = JourneyGenerator.generate(key, now, zoneId,
            progress, proposed,
            profile.dailyAyahs, content, backlogThreshold, passageCare, catalog)
        return if (generated.isUntouchedEmptyEvening()) generated.copy(completedAt = null) else generated
    }

    private fun DailyJourney.isUntouchedEmptyEvening() = key.type == JourneyType.EVENING &&
        items.all { it.status == JourneyItemStatus.UNAVAILABLE && it.targetAyahs.isEmpty() }

    suspend fun get(key: JourneyKey): DailyJourney? = withContext(Dispatchers.IO) {
        database.withTransaction { read(key) }
    }

    suspend fun list(childId: String): List<DailyJourney> = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        database.withTransaction {
            dao.listJourneys(childId).map { entity -> entity.record(dao.listItems(childId,
                entity.localDate, entity.journeyType)) }
        }
    }

    /** Audio/repetition/card acknowledgement completes an activity, never a recall or mastery. */
    suspend fun acknowledge(key: JourneyKey, itemIndex: Int): DailyJourney =
        complete(key, itemIndex, useStoredRecall = false)

    /** A displayed admitted record must still match the activity inside the transaction. */
    suspend fun completeReviewedCard(key: JourneyKey, itemIndex: Int, contentId: String,
        kind: JourneyStepKind, commitGuard: () -> Unit): DailyJourney {
        require(contentId.isNotBlank() && kind in setOf(JourneyStepKind.WHY_CARD, JourneyStepKind.CLOSING_CARD))
        return complete(key, itemIndex, useStoredRecall = false, reviewedCardId = contentId,
            reviewedCardKind = kind, commitGuard = commitGuard)
    }

    /** Passage activities require fresh typed proof; other recall steps use individual-ayah proof. */
    suspend fun completeFromStoredRecall(key: JourneyKey, itemIndex: Int): DailyJourney =
        complete(key, itemIndex, useStoredRecall = true)

    /** The UI consumes the same authoritative passage targets as the completion transaction. */
    suspend fun missingPassageTargets(key: JourneyKey, itemIndex: Int): List<PassageRecallTarget> =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                val current = checkNotNull(read(key)) { "Journey no longer exists." }
                val item = current.items.getOrNull(itemIndex)
                    ?: throw IllegalArgumentException("Journey step does not exist.")
                require(item.kind.isPassageStep()) { "This journey activity is not a passage recall." }
                if (item.status == JourneyItemStatus.COMPLETED) return@withTransaction emptyList()
                check(item.status == JourneyItemStatus.PENDING && current.currentItem?.index == itemIndex) {
                    "Complete the current available journey step first."
                }
                val catalog = checkNotNull(catalogProvider()) { "Passage recall requires the canonical Quran catalog." }
                val requirements = item.passageRequirements(catalog)
                check(requirements.isNotEmpty()) { "Passage recall requires a canonical adjacent range." }
                PassageJourneyRequirements.missingRequirements(requirements,
                    passageEvidenceInside(key.childId.toString(), catalog),
                    key.childId, current.generatedAt, clock.instant())
            }
        }

    /** Confirm the same complete target list that the source review presented to the family. */
    suspend fun completeMeaningReview(key: JourneyKey, itemIndex: Int,
        reviewedAyahs: List<AyahKey>): DailyJourney =
        complete(key, itemIndex, useStoredRecall = false, reviewedMeaningAyahs = reviewedAyahs)

    /** Parent authorization is required at the UI boundary, including enabling/disabling anchors. */
    suspend fun saveAnchor(childId: String, anchor: HabitAnchor) = withContext(Dispatchers.IO) {
        val child = ChildId.parse(childId)
        require(anchor.childId == child) { "Habit anchor belongs to another child." }
        database.withTransaction {
            coroutineContext.ensureActive()
            check(parentIsAuthorized()) { "Fresh parent authorization is required." }
            check(database.dao().getChild(childId) != null) { "Child no longer exists." }
            dao.upsertAnchor(anchor.entity())
            coroutineContext.ensureActive()
            check(parentIsAuthorized()) { "Parent authorization expired before commit." }
        }
    }

    suspend fun anchors(childId: String): List<HabitAnchor> = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        dao.listAnchors(childId).map { it.record() }
    }

    suspend fun deleteAnchor(childId: String, anchorId: UUID) = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        database.withTransaction {
            coroutineContext.ensureActive()
            check(parentIsAuthorized()) { "Fresh parent authorization is required." }
            dao.deleteAnchor(childId, anchorId.toString())
            coroutineContext.ensureActive()
            check(parentIsAuthorized()) { "Parent authorization expired before commit." }
        }
        Unit
    }

    /** Playback must be started explicitly by the child/parent after restoring this cursor. */
    suspend fun saveCompanion(childId: String, state: CompanionState) = withContext(Dispatchers.IO) {
        val child = ChildId.parse(childId)
        require(state.session.childId == child) { "Companion session belongs to another child." }
        database.withTransaction {
            check(database.dao().getChild(childId) != null) { "Child no longer exists." }
            dao.upsertCompanion(state.entity())
        }
    }

    suspend fun companion(childId: String): CompanionState? = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        dao.getCompanion(childId)?.record()
    }

    suspend fun clearCompanion(childId: String) = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        dao.deleteCompanion(childId)
    }

    private suspend fun complete(key: JourneyKey, itemIndex: Int, useStoredRecall: Boolean,
        reviewedMeaningAyahs: List<AyahKey>? = null, reviewedCardId: String? = null,
        reviewedCardKind: JourneyStepKind? = null, commitGuard: () -> Unit = {}): DailyJourney =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                coroutineContext.ensureActive(); commitGuard()
                val current = checkNotNull(read(key)) { "Journey no longer exists." }
                val item = current.items.getOrNull(itemIndex)
                    ?: throw IllegalArgumentException("Journey step does not exist.")
                if (reviewedCardId != null) require(item.contentId == reviewedCardId && item.kind == reviewedCardKind)
                if (item.status == JourneyItemStatus.COMPLETED) return@withTransaction current
                check(item.status == JourneyItemStatus.PENDING) { "Unavailable source/empty queue cannot be completed." }
                check(current.currentItem?.index == itemIndex) { "Complete the current journey step first." }
                check(item.kind.requiresVerifiedRecall == useStoredRecall) {
                    "Recall activities require persisted parent-verified recall; listening is only an activity."
                }
                if (item.kind == JourneyStepKind.MEANING) {
                    require(reviewedMeaningAyahs == item.targetAyahs) { "Review every original meaning target before confirming." }
                } else require(reviewedMeaningAyahs == null) { "This is not a meaning review step." }
                val at = clock.instant()
                require(!at.isBefore(current.generatedAt)) { "Journey completion cannot precede generation." }
                val evidenceIds = when {
                    !useStoredRecall -> emptySet()
                    item.kind.isPassageStep() -> {
                        val catalog = checkNotNull(catalogProvider()) { "Passage recall requires the canonical Quran catalog." }
                        val requirements = item.passageRequirements(catalog)
                        check(requirements.isNotEmpty()) { "Passage recall requires a canonical adjacent range." }
                        val evidence = passageEvidenceInside(key.childId.toString(), catalog)
                        check(PassageJourneyRequirements.missingRequirements(requirements, evidence,
                            key.childId, current.generatedAt, at).isEmpty()) {
                            "Fresh verified uninterrupted passage recall is still required."
                        }
                        PassageJourneyRequirements.verifiedEvidence(requirements, evidence, key.childId,
                            current.generatedAt, at).map { it.eventId }.toSet()
                    }
                    else -> item.targetAyahs.map { ayah ->
                        checkNotNull(dao.latestVerifiedRecall(key.childId.toString(), ayah.surah, ayah.ayah,
                            current.generatedAt.toEpochMilli(), at.toEpochMilli())) { "Fresh verified recall is still required." }
                    }.toSet()
                }
                val updated = item.copy(status = JourneyItemStatus.COMPLETED, completedAt = at,
                    evidenceEventIds = evidenceIds)
                dao.upsertItem(updated.entity(key))
                val items = current.items.map { if (it.index == itemIndex) updated else it }
                if (items.none { it.status == JourneyItemStatus.PENDING }) dao.completeJourney(
                    key.childId.toString(), key.localDate.toString(), key.type.name, at.toEpochMilli())
                coroutineContext.ensureActive(); commitGuard()
                checkNotNull(read(key))
            }
        }

    private fun read(key: JourneyKey): DailyJourney? {
        val entity = dao.getJourney(key.childId.toString(), key.localDate.toString(), key.type.name)
            ?: return null
        return entity.record(dao.listItems(entity.childId, entity.localDate, entity.journeyType))
    }

    private fun passageEvidenceInside(childId: String, catalog: QuranCatalog): List<PassageRecallEvidence> =
        database.passageRecallDao().list(childId).map { it.toEvidence().validateAgainst(catalog) }
}

private fun JourneyStepKind.isPassageStep() = this == JourneyStepKind.LINK || this == JourneyStepKind.CONNECTED_RECITATION

private fun JourneyItem.passageRequirements(catalog: QuranCatalog): List<PassageRecallTarget> =
    if (passageRecallTargets.isEmpty()) PassageJourneyRequirements.targets(kind, targetAyahs, catalog)
    else passageRecallTargets.onEach { it.validateAgainst(catalog) }

private fun DailyJourney.entity() = JourneyEntity().also {
    it.childId = key.childId.toString(); it.localDate = key.localDate.toString(); it.journeyType = key.type.name
    it.zoneId = zoneId; it.generatedAtMillis = generatedAt.toEpochMilli(); it.reviewOnly = reviewOnly
    it.generationAlgorithmVersion = generationAlgorithmVersion; it.reviewAlgorithmVersion = reviewAlgorithmVersion
    it.completedAtMillis = completedAt?.toEpochMilli()
}

private fun JourneyEntity.record(items: List<JourneyItemEntity>) = DailyJourney(
    JourneyKey(ChildId.parse(childId), LocalDate.parse(localDate), JourneyType.valueOf(journeyType)),
    zoneId, Instant.ofEpochMilli(generatedAtMillis), reviewOnly, items.map { it.record() },
    generationAlgorithmVersion, reviewAlgorithmVersion, completedAtMillis?.let(Instant::ofEpochMilli))

private fun JourneyItem.entity(key: JourneyKey) = JourneyItemEntity().also {
    it.childId = key.childId.toString(); it.localDate = key.localDate.toString(); it.journeyType = key.type.name
    it.stepIndex = index; it.kind = kind.name; it.targetAyahs = encodeAyahs(targetAyahs); it.status = status.name
    it.unavailableReason = unavailableReason?.name; it.contentId = contentId
    it.completedAtMillis = completedAt?.toEpochMilli(); it.evidenceEventIds = JSONArray(evidenceEventIds.sorted()).toString()
    it.passageRecallTargets = writeJourneyPassageTargets(passageRecallTargets)
}

private fun JourneyItemEntity.record(): JourneyItem {
    val evidence = JSONArray(evidenceEventIds)
    return JourneyItem(stepIndex, JourneyStepKind.valueOf(kind), decodeAyahs(targetAyahs),
        JourneyItemStatus.valueOf(status), unavailableReason?.let(JourneyUnavailableReason::valueOf),
        contentId, completedAtMillis?.let(Instant::ofEpochMilli),
        (0 until evidence.length()).map { evidence.getString(it) }.toSet(),
        readJourneyPassageTargets(passageRecallTargets))
}

/** Shared with Room backup import/export; bounded metadata is references only, never source text. */
fun writeJourneyPassageTargets(targets: List<PassageRecallTarget>): String {
    require(targets.size <= JourneyItem.MAX_PASSAGE_TARGETS && targets.distinct().size == targets.size)
    return JSONArray().apply {
        targets.forEach { put(JSONArray().put(it.kind.name).put(it.surah).put(it.startAyah)
            .put(it.endAyah).put(it.anchorAyah)) }
    }.toString()
}

fun readJourneyPassageTargets(value: String): List<PassageRecallTarget> {
    require(value.length <= 4_096) { "Journey passage metadata is too large." }
    val array = JSONArray(value)
    require(array.length() <= JourneyItem.MAX_PASSAGE_TARGETS) { "Too many journey passage targets." }
    val targets = (0 until array.length()).map { index ->
        val target = array.getJSONArray(index)
        require(target.length() == 5 && target.get(0) is String) { "Journey passage target has invalid fields." }
        fun number(field: Int): Int {
            val item = target.get(field)
            require(item is Int || item is Long) { "Journey passage references must be integer values." }
            val integer = (item as Number).toLong()
            require(integer in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
            return integer.toInt()
        }
        PassageRecallTarget(PassageRecallKind.valueOf(target.getString(0)), number(1), number(2), number(3), number(4))
    }
    require(targets.distinct().size == targets.size) { "Journey passage targets must be unique." }
    return targets
}

private fun HabitAnchor.entity() = HabitAnchorEntity().also {
    it.childId = childId.toString(); it.id = id.toString(); it.anchorType = type.name
    it.labelAr = labelAr; it.labelEn = labelEn; it.clockMinutes = optionalClockTime?.let { time -> time.hour * 60 + time.minute }
    it.enabled = enabled; it.journeyType = journeyType.name
}

private fun HabitAnchorEntity.record() = HabitAnchor(UUID.fromString(id), ChildId.parse(childId),
    HabitAnchorType.valueOf(anchorType), labelAr, labelEn,
    clockMinutes?.let { minutes -> LocalTime.of(minutes / 60, minutes % 60) }, enabled, JourneyType.valueOf(journeyType))

private fun CompanionState.entity() = CompanionEntity().also {
    it.childId = session.childId.toString(); it.mode = session.mode.name; it.ayahs = encodeAyahs(session.ayahs)
    it.repeatCount = session.repeatCount; it.currentAyahIndex = currentAyahIndex; it.currentRepeatIndex = currentRepeatIndex
}

private fun CompanionEntity.record() = CompanionState(CompanionSession(ChildId.parse(childId),
    CompanionMode.valueOf(mode), decodeAyahs(ayahs), repeatCount), currentAyahIndex, currentRepeatIndex)

private fun encodeAyahs(ayahs: List<AyahKey>): String = JSONArray().apply {
    ayahs.forEach { put(JSONArray().put(it.surah).put(it.ayah)) }
}.toString()

private fun decodeAyahs(value: String): List<AyahKey> = JSONArray(value).let { array ->
    (0 until array.length()).map { index -> array.getJSONArray(index).let { AyahKey(it.getInt(0), it.getInt(1)) } }
}

private fun ProgressEntity.progress() = AyahProgress(ChildId.parse(childId), AyahKey(surah, ayah),
    MemorizationStatus.valueOf(status), firstLearnedAtMillis?.let(Instant::ofEpochMilli),
    lastRecallAtMillis?.let(Instant::ofEpochMilli), lastReviewedAtMillis?.let(Instant::ofEpochMilli),
    successfulRecallCount, recentFailureCount, difficultyScore, nextReviewAtMillis?.let(Instant::ofEpochMilli),
    Instant.ofEpochMilli(updatedAtMillis))
