package com.qurangarden.app.feature

import com.qurangarden.core.learning.LearningExerciseKind
import com.qurangarden.core.learning.LearningExercisePolicy
import com.qurangarden.core.learning.LearningExerciseResult
import com.qurangarden.core.learning.LearningExerciseTarget
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.util.UUID

/** A transient request is revoked by navigation, background, profile changes and restore. */
data class LearningPracticeRequest(
    val requestId: UUID,
    val childId: ChildId,
    val securityEpoch: Int,
    val ayah: AyahKey,
    val ageBand: AgeBand,
    val openedAt: Instant,
    val target: LearningExerciseTarget? = null,
    val saved: Boolean = false,
) {
    init {
        require(openedAt >= Instant.EPOCH)
        require(securityEpoch >= 0)
        require(target == null || target.childId == childId && target.sessionId == requestId && target.ayah == ayah)
        require(!saved || target != null)
    }

    fun choose(kind: LearningExerciseKind, catalog: QuranCatalog): LearningPracticeRequest {
        require(target == null && !saved)
        val end = if (kind == LearningExerciseKind.ARRANGE_AYAHS)
            minOf(ayah.ayah + LearningExercisePolicy.forAge(ageBand).orderingAyahLimit - 1,
                requireNotNull(catalog.surah(ayah.surah)).ayahCount)
        else ayah.ayah
        return copy(target = LearningExerciseTarget(childId, requestId, kind, ayah, end))
    }

    fun belongsTo(state: AppState, foreground: Boolean): Boolean = foreground && !state.loading &&
        state.pinReady && !state.fatalStorageError && state.practice == this && state.selectedChildId == childId.toString() &&
        state.child?.ageBand == ageBand && state.securityEpoch == securityEpoch && !state.parentOpen &&
        state.gateAction == null && !state.settingsOpen && state.passageRecall == null &&
        state.catalog?.verse(ayah) != null

    fun canSave(result: LearningExerciseResult, state: AppState, foreground: Boolean, at: Instant): Boolean =
        !saved && belongsTo(state, foreground) && target != null && result.target == target &&
            result.occurredAt >= openedAt && result.occurredAt <= at
}
