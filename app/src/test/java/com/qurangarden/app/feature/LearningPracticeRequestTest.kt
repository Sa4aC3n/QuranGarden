package com.qurangarden.app.feature

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.ChildRecord
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.learning.LearningExerciseAction
import com.qurangarden.core.learning.LearningExerciseKind
import com.qurangarden.core.learning.LearningExercisePreparation
import com.qurangarden.core.learning.LearningExerciseResult
import com.qurangarden.core.learning.LearningExercises
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The same revocation policy is evaluated again inside the persistence transaction. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LearningPracticeRequestTest {
    private val child = ChildRecord("a12b34cd-1234-4567-890a-bcdef0123456", "Amal",
        AgeBand.AGES_7_TO_9, 12)
    private val other = child.copy(id = "b12b34cd-1234-4567-890a-bcdef0123456", name = "Noor")
    private val openedAt = Instant.parse("2026-10-13T12:00:00Z")
    private val now = openedAt.plusSeconds(30)
    private lateinit var catalog: QuranCatalog

    @Before fun loadCanonicalSource() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }

    @Test fun selectionKeepsTheFreshChildRequestIdentityAndUsesAnAgeBoundedCanonicalRange() {
        for ((age, size) in listOf(AgeBand.AGES_4_TO_6 to 2, AgeBand.AGES_7_TO_9 to 3,
            AgeBand.AGES_10_TO_12 to 4, AgeBand.AGES_13_AND_UP to 5)) {
            val initial = request(age = age)
            val chosen = initial.choose(LearningExerciseKind.ARRANGE_AYAHS, catalog)
            val target = checkNotNull(chosen.target)
            assertEquals(initial.requestId, target.sessionId)
            assertEquals(initial.childId, target.childId)
            assertEquals(initial.ayah, target.ayah)
            assertEquals(size, target.endAyah - target.ayah.ayah + 1)
            assertNull(initial.target)
        }
        val lastPair = request(ayah = AyahKey(114, 5)).choose(LearningExerciseKind.ARRANGE_AYAHS, catalog)
        assertEquals(6, checkNotNull(lastPair.target).endAyah)
        assertThrows(IllegalArgumentException::class.java) {
            request(ayah = AyahKey(114, 6)).choose(LearningExerciseKind.ARRANGE_AYAHS, catalog)
        }
    }

    @Test fun selectedOrSavedRequestCannotBeReusedToChooseAnotherExercise() {
        val chosen = readyRequest()
        assertThrows(IllegalArgumentException::class.java) {
            chosen.choose(LearningExerciseKind.COMPLETE_AYAH, catalog)
        }
        assertThrows(IllegalArgumentException::class.java) {
            chosen.copy(saved = true).choose(LearningExerciseKind.PROGRESSIVE_HIDE, catalog)
        }
    }

    @Test fun childOwnedCompletionCanCommitWhileBusyAndDoesNotNeedAParentGrant() {
        val chosen = readyRequest()
        val result = completed(chosen, now)
        assertTrue(chosen.belongsTo(state(chosen), true))
        assertTrue(chosen.canSave(result, state(chosen), true, now))
        assertTrue(chosen.canSave(result, state(chosen).copy(busy = true), true, now))
        assertFalse(result.audioRequested)
        assertTrue(result.selfReported)
    }

    @Test fun cancellationReplacementChildSwitchDeletedProfileAndEpochChangeRevokePendingSave() {
        val chosen = readyRequest()
        val result = completed(chosen, now)
        val state = state(chosen)
        for (blocked in listOf(state.copy(practice = null),
            state.copy(practice = chosen.copy(requestId = UUID.randomUUID(), target = null)),
            state.copy(selectedChildId = other.id, profiles = listOf(child, other)),
            state.copy(profiles = emptyList()), state.copy(securityEpoch = 8))) {
            assertFalse(chosen.canSave(result, blocked, true, now))
        }
    }

    @Test fun backgroundParentGateSettingsSourceFailureAndLoadFailureRevokePendingSave() {
        val chosen = readyRequest()
        val result = completed(chosen, now)
        val state = state(chosen)
        assertFalse(chosen.canSave(result, state, false, now))
        for (blocked in listOf(state.copy(parentOpen = true), state.copy(gateAction = GateAction.OPEN_PARENT),
            state.copy(gateAction = GateAction.VERIFY_SESSION), state.copy(gateAction = GateAction.VERIFY_PASSAGE),
            state.copy(settingsOpen = true), state.copy(pinReady = false), state.copy(catalog = null),
            state.copy(loading = true), state.copy(fatalStorageError = true))) {
            assertFalse(chosen.canSave(result, blocked, true, now))
        }
    }

    @Test fun changingAgeWhileKeepingTheSameChildIdDoesNotBorrowTheOldPracticePolicy() {
        val chosen = readyRequest()
        val blocked = state(chosen).copy(profiles = listOf(child.copy(ageBand = AgeBand.AGES_4_TO_6)))
        assertFalse(chosen.canSave(completed(chosen, now), blocked, true, now))
    }

    @Test fun resultFromAnotherChildOrRequestCannotBeReplayedIntoTheVisiblePractice() {
        val chosen = readyRequest()
        val anotherRequest = request().choose(LearningExerciseKind.PROGRESSIVE_HIDE, catalog)
        val anotherChild = request().copy(childId = ChildId.parse(other.id))
            .choose(LearningExerciseKind.PROGRESSIVE_HIDE, catalog)
        assertFalse(chosen.canSave(completed(anotherRequest, now), state(chosen), true, now))
        assertFalse(chosen.canSave(completed(anotherChild, now), state(chosen), true, now))
    }

    @Test fun completionTimestampMustFallInsideTheLiveRequestWindow() {
        val chosen = readyRequest()
        assertFalse(chosen.canSave(completed(chosen, openedAt.minusMillis(1)), state(chosen), true, now))
        assertFalse(chosen.canSave(completed(chosen, now.plusMillis(1)), state(chosen), true, now))
        assertTrue(chosen.canSave(completed(chosen, openedAt), state(chosen), true, now))
        assertTrue(chosen.canSave(completed(chosen, now), state(chosen), true, now))
    }

    @Test fun alreadySavedPresentationCannotSendAnotherPersistenceRequest() {
        val chosen = readyRequest()
        val saved = chosen.copy(saved = true)
        assertFalse(saved.canSave(completed(chosen, now), state(saved), true, now))
        assertFalse(chosen.canSave(completed(chosen, now), state(saved), true, now))
    }

    @Test fun invalidEpochImpossibleSavedDraftAndBorrowedTargetAreRejectedBeforeDisplay() {
        val initial = request()
        assertThrows(IllegalArgumentException::class.java) { initial.copy(securityEpoch = -1) }
        assertThrows(IllegalArgumentException::class.java) { initial.copy(saved = true) }
        assertThrows(IllegalArgumentException::class.java) { initial.copy(openedAt = Instant.EPOCH.minusMillis(1)) }
        assertThrows(IllegalArgumentException::class.java) {
            initial.copy(target = request().choose(LearningExerciseKind.PROGRESSIVE_HIDE, catalog).target)
        }
    }

    private fun request(age: AgeBand = child.ageBand, ayah: AyahKey = AyahKey(114, 1)) =
        LearningPracticeRequest(UUID.randomUUID(), ChildId.parse(child.id), 7, ayah, age, openedAt)

    private fun readyRequest() = request().choose(LearningExerciseKind.PROGRESSIVE_HIDE, catalog)

    private fun state(request: LearningPracticeRequest) = AppState(loading = false, pinReady = true,
        profiles = listOf(child), selectedChildId = child.id, catalog = catalog, securityEpoch = 7,
        practice = request)

    private fun completed(request: LearningPracticeRequest, at: Instant): LearningExerciseResult {
        val target = checkNotNull(request.target)
        var session = (LearningExercises.prepare(target, catalog, request.ageBand) as
            LearningExercisePreparation.Ready).session
        repeat(session.challenge.words.size) {
            session = session.dispatch(request.childId, target.exerciseId, LearningExerciseAction.HideMoreWords)
        }
        return checkNotNull(session.dispatch(request.childId, target.exerciseId,
            LearningExerciseAction.SelfAssess(true, at)).result)
    }
}
