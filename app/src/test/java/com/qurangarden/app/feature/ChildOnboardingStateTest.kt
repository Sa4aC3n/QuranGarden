package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildRecord
import com.qurangarden.core.model.AgeBand
import org.junit.Assert.*
import org.junit.Test

/** The same live-request policy used by presentation and transaction guards. */
class ChildOnboardingStateTest {
    private val id = "a12b34cd-1234-4567-890a-bcdef0123456"
    private val token = "b12b34cd-1234-4567-890a-bcdef0123456"
    private val request = ChildProfileCreateRequest(id, 7, token)
    private val parent = AppState(loading = false, pinReady = true, parentOpen = true,
        securityEpoch = 7, profileCreate = request)

    @Test fun oneAuthorizedDraftRemainsEligibleDuringSaveWithoutBecomingAStoredChild() {
        assertEquals(request, parent.activeChildCreation)
        assertTrue(request.canCommit(parent, id, 7, token))
        assertTrue(request.canCommit(parent.copy(busy = true), id, 7, token))
        assertNull(parent.child)
        assertTrue(parent.profiles.isEmpty())
    }

    @Test fun cancelInvalidatesTheLiveGuardEvenWhenSavingAndALaterRequestCannotReuseIt() {
        val cancelled = parent.copy(busy = true, profileCreate = null)
        assertNull(cancelled.activeChildCreation)
        assertFalse(request.canCommit(cancelled, id, 7, token))
        val reopened = parent.copy(profileCreate = request.copy(requestId = "c12b34cd-1234-4567-890a-bcdef0123456"))
        assertFalse(request.canCommit(reopened, id, 7, token))
    }

    @Test fun revokedParentAndNewEpochInvalidateOldRequestEvenAfterReunlock() {
        val locked = parent.copy(parentOpen = false, securityEpoch = 8)
        assertNull(locked.activeChildCreation)
        assertFalse(request.canCommit(locked, id, 7, token))
        val unlocked = locked.copy(parentOpen = true)
        assertNull(unlocked.activeChildCreation)
        assertFalse(request.canCommit(unlocked, id, 7, token))
        val fresh = request.copy(securityEpoch = 8, requestId = "c12b34cd-1234-4567-890a-bcdef0123456")
        assertTrue(fresh.canCommit(unlocked.copy(profileCreate = fresh), id, 8, fresh.requestId))
    }

    @Test fun storedOrRestoredProfileWithTheDraftUuidPreventsRepeatedCreation() {
        val saved = ChildRecord(id, "نبتة", AgeBand.AGES_7_TO_9, 12)
        val state = parent.copy(profiles = listOf(saved))
        assertNull(state.activeChildCreation)
        assertFalse(request.canCommit(state, id, 7, token))
        assertEquals(saved, state.profiles.single())
    }

    @Test fun gateSettingsLoadingAndStorageFailureNeverExposeOrAuthorizeACreationDraft() {
        for (blocked in listOf(parent.copy(gateAction = GateAction.OPEN_PARENT),
            parent.copy(gateAction = GateAction.VERIFY_SESSION), parent.copy(settingsOpen = true),
            parent.copy(loading = true), parent.copy(fatalStorageError = true), parent.copy(pinReady = false),
            parent.copy(deleteChildId = id))) {
            assertNull(blocked.activeChildCreation)
            assertFalse(request.canCommit(blocked, id, 7, token))
        }
    }

    @Test fun payloadIdentityEpochAndTokenCannotBeBorrowedFromAnotherDraft() {
        assertFalse(request.canCommit(parent, "d12b34cd-1234-4567-890a-bcdef0123456", 7, token))
        assertFalse(request.canCommit(parent, id, 8, token))
        assertFalse(request.canCommit(parent, id, 7, "c12b34cd-1234-4567-890a-bcdef0123456"))
        val other = request.copy(childId = "d12b34cd-1234-4567-890a-bcdef0123456")
        assertFalse(request.canCommit(parent.copy(profileCreate = other), id, 7, token))
    }

    @Test fun anotherExistingChildDoesNotBlockAnIndependentNewDraftOrChangeParentLanguage() {
        val other = ChildRecord("d12b34cd-1234-4567-890a-bcdef0123456", "نور", AgeBand.AGES_4_TO_6, 12)
        val state = parent.copy(profiles = listOf(other), selectedChildId = other.id, language = "en")
        assertEquals(request, state.activeChildCreation)
        assertTrue(request.canCommit(state, id, 7, token))
        assertEquals("en", state.displayLanguage)
        assertEquals(listOf(other), state.profiles)
    }

    @Test fun malformedOrNoncanonicalDraftIdentitiesAreRejectedBeforeTheyCanEnterState() {
        for (invalid in listOf("not-a-uuid", id.uppercase())) {
            try { ChildProfileCreateRequest(invalid, 7, token); fail("Invalid child identity") }
            catch (_: IllegalArgumentException) { }
        }
        for (invalid in listOf("not-a-uuid", token.uppercase())) {
            try { ChildProfileCreateRequest(id, 7, invalid); fail("Invalid request identity") }
            catch (_: IllegalArgumentException) { }
        }
        try { ChildProfileCreateRequest(id, -1, token); fail("Invalid epoch") }
        catch (_: IllegalArgumentException) { }
    }
}
