package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildRecord
import com.qurangarden.app.data.ChildConfiguration
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.core.audio.PassiveListeningPlan
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.ChildAudioReaderSelection
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.CompanionSession
import com.qurangarden.core.journey.CompanionState
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PassiveListeningAccessTest {
    private val child = ChildRecord("11111111-1111-4111-8111-111111111111", "Amal", AgeBand.AGES_7_TO_9, 12)
    private val other = child.copy(id = "22222222-2222-4222-8222-222222222222")
    private val key = AyahKey(114, 1)
    private val owner = ChildId.parse(child.id)
    private val plan = PassiveListeningPlan(CompanionState(CompanionSession(owner,
        CompanionMode.BEDTIME, listOf(key))), 15)
    private val state = AppState(loading = false, pinReady = true, profiles = listOf(child, other),
        selectedChildId = child.id, securityEpoch = 7)

    private fun allowed(current: AppState = state, foreground: Boolean = true, visible: Boolean = true,
        guided: Boolean = false, requestedChild: String = child.id, requestedEpoch: Int = 7,
        companionChild: String? = child.id) = PassiveListeningAccess.mayUseControls(current, foreground,
        companionChild, visible, guided, requestedChild, requestedEpoch)

    @Test fun realSelectedExistingChildAndVisibleCompanionPermitAnExplicitRequest() {
        assertTrue(allowed())
        assertTrue(PassiveListeningAccess.eligibility(state, true, true, false).mayStart(plan))
    }

    @Test fun callbacksFromAnOlderChildOrSecurityEpochCannotStartPauseResumeOrStop() {
        assertFalse(allowed(requestedChild = other.id))
        assertFalse(allowed(requestedEpoch = 6))
        assertFalse(allowed(current = state.copy(securityEpoch = 8)))
        assertFalse(allowed(current = state.copy(selectedChildId = other.id)))
        assertFalse(allowed(companionChild = other.id))
        assertFalse(allowed(companionChild = null))
    }

    @Test fun backgroundHiddenCompanionAndTeacherPlaybackRejectControls() {
        assertFalse(allowed(foreground = false))
        assertFalse(allowed(visible = false))
        assertFalse(allowed(guided = true))
    }

    @Test fun everyVisibleLearningStepIsForegroundOnlyIncludingHiddenRecallAndComplete() {
        for (step in QgmmStep.entries) {
            val complete = step == QgmmStep.COMPLETE
            val session = SessionRecord(child.id, 114, 1, 2, step.name, recallSuccess = complete,
                linked = complete, parentConfirmed = complete, startedAtMillis = 100,
                completedAtMillis = if (complete) 101 else null)
            assertFalse(step.name, allowed(state.copy(session = session, sessionVisible = true)))
        }
    }

    @Test fun wholePassageRecallAndAllAssistedStagesRejectPassiveAudio() {
        val target = PassageRecallTarget(PassageRecallKind.CONTINUOUS, 114, 1, 2, 2)
        val draft = PassageRecallDraft(UUID.randomUUID().toString(), child.id, 7, target)
        for (blocked in listOf(draft, draft.hide(), draft.hide().revealHelp(), draft.hide().assess(true))) {
            assertFalse(allowed(state.copy(passageRecall = blocked)))
        }
    }

    @Test fun exercisePracticeAndSourceOverlayCannotShareAnActivePassiveStart() {
        val practice = LearningPracticeRequest(UUID.randomUUID(), owner, 7, key, child.ageBand, Instant.EPOCH)
        assertFalse(allowed(state.copy(practice = practice)))
        assertFalse(allowed(state.copy(sourceMeaningOverlay = InlineMeaningScope(owner, 7, key))))
        assertFalse(allowed(state.copy(content = state.content.copy(
            journeyMeanings = JourneyMeaningsPanelModel("actual-preview", child.id, 7, emptyList())))))
    }

    @Test fun everyParentPinGateAndSettingsOverlayRevokesTheVisibleRequest() {
        assertFalse(allowed(state.copy(parentOpen = true)))
        assertFalse(allowed(state.copy(settingsOpen = true)))
        for (gate in GateAction.entries) assertFalse(gate.name, allowed(state.copy(gateAction = gate)))
    }

    @Test fun loadingSourceFailureStorageFailureAndDeletedOwnerCannotMintPermission() {
        for (blocked in listOf(state.copy(loading = true), state.copy(fatalStorageError = true),
            state.copy(sourceUnavailable = true), state.copy(profiles = listOf(other)),
            state.copy(selectedChildId = null))) assertFalse(allowed(blocked))
    }

    @Test fun selectedChildReaderIsSeparateFromLegacySettingsAndBindsThePassiveTap() {
        val selected = state.copy(childConfiguration = ChildConfiguration(child, null, null,
            ChildAudioReaderSelection(owner, AudioReader.SUDAIS, Instant.EPOCH)))
        val scope = PassiveListeningAccess.eligibility(selected, true, true, false)
        assertEquals(AudioReader.SUDAIS, scope.reader)
        assertFalse(scope.mayStart(plan))
        assertTrue(scope.mayStart(PassiveListeningPlan(CompanionState(CompanionSession(owner,
            CompanionMode.BEDTIME, listOf(key))), 15, AudioReader.SUDAIS)))
    }
}
