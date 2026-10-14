package com.qurangarden.app.feature

import com.qurangarden.app.data.ChildConfiguration
import com.qurangarden.app.data.ChildRecord
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.ChildAudioReaderSelection
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.ChildId
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class AudioDownloadConsentScopeTest {
    private val child = ChildRecord("10000000-0000-0000-0000-000000000001", "Alias", AgeBand.AGES_7_TO_9, 1L)
    private val identity = "a".repeat(64)
    private val state = AppState(loading = false, pinReady = true, profiles = listOf(child),
        selectedChildId = child.id, childConfiguration = ChildConfiguration(child, null, null),
        parentOpen = true, securityEpoch = 7)
    private val scope = AudioDownloadConsentScope(ChildId.parse(child.id), 7, AudioReader.MISHARY, identity)

    @Test fun explicitApprovalMatchesOnlyItsActualChildGrantReaderAndSource() {
        assertTrue(scope.mayCommit(state, true, identity))
        assertFalse(scope.mayCommit(state, true, "b".repeat(64)))
        assertFalse(scope.mayCommit(state, true, null))
        assertFalse(scope.mayCommit(state.copy(securityEpoch = 8), true, identity))
        assertFalse(scope.mayCommit(state.copy(selectedChildId = null), true, identity))
    }

    @Test fun readerChangeCannotTurnAnOldConsentIntoANewReaderRequest() {
        val changed = state.copy(childConfiguration = ChildConfiguration(child, null, null,
            ChildAudioReaderSelection(ChildId.parse(child.id), AudioReader.SUDAIS, Instant.ofEpochMilli(2))))
        assertFalse(scope.mayCommit(changed, true, identity))
        assertTrue(scope.copy(reader = AudioReader.SUDAIS).mayCommit(changed, true, identity))
    }

    @Test fun backgroundChildModeAndParentOverlaysCannotCommit() {
        assertFalse(scope.mayCommit(state, false, identity))
        listOf(state.copy(parentOpen = false), state.copy(pinReady = false), state.copy(gateAction = GateAction.OPEN_PARENT),
            state.copy(settingsOpen = true), state.copy(deleteChildId = child.id)).forEach {
            assertFalse(scope.mayCommit(it, true, identity))
        }
    }

    @Test fun missingOrLoadingConfigurationCannotCreateARequest() {
        listOf(state.copy(loading = true), state.copy(fatalStorageError = true), state.copy(childConfiguration = null),
            state.copy(profiles = emptyList())).forEach { assertFalse(scope.mayCommit(it, true, identity)) }
    }

    @Test fun sourceIdentityCannotBeAnArbitraryRecordingUrlOrUnverifiedReference() {
        listOf("", "https://example.test/file.mp3", "A".repeat(64), "a".repeat(63)).forEach {
            try { AudioDownloadConsentScope(ChildId.parse(child.id), 7, AudioReader.MISHARY, it); fail() }
            catch (_: IllegalArgumentException) { }
        }
    }
}
