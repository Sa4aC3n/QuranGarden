package com.qurangarden.core.sync

import com.qurangarden.core.learning.*
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.util.UUID

/** Portable practice, without source text, recordings, parent verification or mastery credit. */
data class BackupExerciseAttempt(val exerciseId: String, val childId: String, val sessionId: String,
    val kind: String, val surah: Int, val startAyah: Int, val endAyah: Int,
    val correctItems: Int, val totalItems: Int, val assisted: Boolean, val selfReported: Boolean,
    val audioRequested: Boolean, val selectedChoiceId: String?, val orderedAyahs: List<AyahKey>,
    val occurredAtMillis: Long, val stamp: SyncStamp) {
    fun target(): LearningExerciseTarget = LearningExerciseTarget(ChildId.parse(childId),
        UUID.fromString(canonicalUuid(sessionId)), LearningExerciseKind.valueOf(kind), AyahKey(surah, startAyah), endAyah)

    fun validate(): BackupExerciseAttempt = apply {
        val target = target()
        require(exerciseId == target.exerciseId) { "Exercise identity disagrees with its immutable target." }
        require(occurredAtMillis >= 0 && stamp.updatedAtMillis >= occurredAtMillis)
        domainResult()
    }

    fun domainResult(): LearningExerciseResult = LearningExerciseResult.restore(target(), correctItems,
        totalItems, assisted, selfReported, audioRequested, selectedChoiceId, orderedAyahs,
        Instant.ofEpochMilli(occurredAtMillis))

    /** Rebuilds choices only from the verified catalog; it never invents or transports text. */
    fun validateAgainst(catalog: QuranCatalog): BackupExerciseAttempt = apply {
        validate()
        val ready = LearningExercises.prepare(target(), catalog, AgeBand.AGES_13_AND_UP)
        require(ready is LearningExercisePreparation.Ready) { "Exercise target is unavailable in the canonical catalog." }
        var session = ready.session
        val child = target().childId
        fun applyAction(action: LearningExerciseAction) { session = session.dispatch(child, exerciseId, action) }
        when (session.challenge.target.kind) {
            LearningExerciseKind.PROGRESSIVE_HIDE -> {
                while (session.hiddenWordCount < session.challenge.words.size) applyAction(LearningExerciseAction.HideMoreWords)
                applyAction(LearningExerciseAction.SelfAssess(correctItems == 1, Instant.ofEpochMilli(occurredAtMillis)))
            }
            LearningExerciseKind.ARRANGE_AYAHS -> {
                orderedAyahs.forEach { applyAction(LearningExerciseAction.AppendAyah(it)) }
                applyAction(LearningExerciseAction.Submit(Instant.ofEpochMilli(occurredAtMillis)))
            }
            else -> {
                if (audioRequested) applyAction(LearningExerciseAction.RequestAudio)
                applyAction(LearningExerciseAction.SelectChoice(requireNotNull(selectedChoiceId)))
                applyAction(LearningExerciseAction.Submit(Instant.ofEpochMilli(occurredAtMillis)))
            }
        }
        val result = requireNotNull(session.result)
        require(result.correctItems == correctItems && result.totalItems == totalItems) {
            "Exercise score disagrees with its canonical answer references."
        }
    }

    companion object { const val MAX_ORDERED_AYAHS = 5 }
}

fun LearningExerciseResult.backup(stamp: SyncStamp) = BackupExerciseAttempt(exerciseId,
    target.childId.toString(), target.sessionId.toString(), target.kind.name, target.ayah.surah,
    target.ayah.ayah, target.endAyah, correctItems, totalItems, assisted, selfReported, audioRequested,
    selectedChoiceId, orderedAyahs.toList(), occurredAt.toEpochMilli(), stamp)
