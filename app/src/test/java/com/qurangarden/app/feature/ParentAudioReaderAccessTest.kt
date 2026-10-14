package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildConfiguration
import com.qurangarden.app.data.ChildRecord
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.ChildId
import org.junit.Assert.*
import org.junit.Test

class ParentAudioReaderAccessTest {
    private val child = ChildRecord("10000000-0000-0000-0000-000000000001", "Alias", AgeBand.AGES_7_TO_9, 1L)
    private val state = AppState(loading = false, pinReady = true, profiles = listOf(child),
        selectedChildId = child.id, childConfiguration = ChildConfiguration(child, null, null),
        parentOpen = true, securityEpoch = 7)
    private val request = ParentAudioReaderRequest(ChildId.parse(child.id), 7, AudioReader.SUDAIS)
    private val sources = AudioReader.entries.toSet()

    @Test fun authenticatedForegroundParentMaySelectACompleteAvailableSourceForTheCurrentChild() {
        assertTrue(ParentAudioReaderAccess.maySelect(state, request, true, sources))
    }

    @Test fun childAndBackgroundCallbacksCannotSelectAReader() {
        assertFalse(ParentAudioReaderAccess.maySelect(state.copy(parentOpen = false), request, true, sources))
        assertFalse(ParentAudioReaderAccess.maySelect(state, request, false, sources))
        assertFalse(ParentAudioReaderAccess.maySelect(state.copy(pinReady = false), request, true, sources))
    }

    @Test fun staleChildOrSecurityEpochCannotCommit() {
        assertFalse(ParentAudioReaderAccess.maySelect(state, request.copy(securityEpoch = 6), true, sources))
        assertFalse(ParentAudioReaderAccess.maySelect(state, request.copy(childId =
            ChildId.parse("10000000-0000-0000-0000-000000000002")), true, sources))
        assertFalse(ParentAudioReaderAccess.maySelect(state.copy(selectedChildId = null), request, true, sources))
        assertFalse(ParentAudioReaderAccess.maySelect(state.copy(childConfiguration = null), request, true, sources))
    }

    @Test fun parentOverlaysRevokeTheReaderAction() {
        listOf(state.copy(gateAction = GateAction.OPEN_PARENT), state.copy(settingsOpen = true),
            state.copy(deleteChildId = child.id), state.copy(profileEdit = ChildProfileEditRequest(
                child.id, 7, "draft", ChildConfiguration(child, null, null)))).forEach {
            assertFalse(ParentAudioReaderAccess.maySelect(it, request, true, sources))
        }
    }

    @Test fun loadingMissingProfileOrStorageFailureCannotManufactureAChoice() {
        listOf(state.copy(loading = true), state.copy(fatalStorageError = true), state.copy(profiles = emptyList())).forEach {
            assertFalse(ParentAudioReaderAccess.maySelect(it, request, true, sources))
        }
    }

    @Test fun unavailableVerifiedSourceCannotBeSelectedByAStaleCallback() {
        assertFalse(ParentAudioReaderAccess.maySelect(state, request, true, setOf(AudioReader.MISHARY)))
        assertFalse(ParentAudioReaderAccess.maySelect(state, request, true, emptySet()))
    }
}
