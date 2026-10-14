package com.qurangarden.app.quran

import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.PassiveListeningEligibility
import com.qurangarden.core.audio.PassiveListeningLease
import com.qurangarden.core.model.ChildId
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassiveListeningOwnerTest {
    private val child = ChildId(UUID.randomUUID())
    private val lease = PassiveListeningLease(UUID.randomUUID(), child, 1_000, 61_000, AudioReader.SUDAIS)
    private val scope = PassiveListeningEligibility(child, true, false, false, false,
        reader = AudioReader.SUDAIS)

    @Test fun onlyTheLiveSelectedOwnerAndReaderCanResumeItsFiniteLease() {
        assertTrue(scope.mayControl(lease))
        assertFalse(scope.copy(reader = AudioReader.MISHARY).mayControl(lease))
        assertFalse(scope.copy(selectedChildId = ChildId(UUID.randomUUID())).mayControl(lease))
        assertFalse(scope.copy(selectedChildId = null).mayControl(lease))
        assertFalse(scope.copy(childExists = false).mayControl(lease))
    }

    @Test fun backgroundLearningAndEveryParentGateRejectTransportWithoutMintingPermission() {
        assertFalse(scope.copy(foreground = false).mayControl(lease))
        assertFalse(scope.copy(learningActive = true).mayControl(lease))
        assertFalse(scope.copy(parentOpen = true).mayControl(lease))
        assertFalse(scope.copy(gateOpen = true).mayControl(lease))
        assertTrue(scope.mayControl(lease))
    }

    @Test fun legacyAbsenceOnlyMatchesTheOriginalReader() {
        assertTrue(storedPassiveReaderMatches(null, AudioReader.MISHARY))
        assertFalse(storedPassiveReaderMatches(null, AudioReader.SUDAIS))
    }

    @Test fun persistedReaderMustMatchExactlyAndUnknownReferencesFailClosed() {
        AudioReader.entries.forEach { selected ->
            AudioReader.entries.forEach { leased ->
                if (selected == leased) assertTrue(storedPassiveReaderMatches(selected.stableRef, leased))
                else assertFalse(storedPassiveReaderMatches(selected.stableRef, leased))
            }
        }
        listOf("", "sudais", "54", "SUDAIS-54", "mishary-999", "https://www.mp3quran.net").forEach {
            AudioReader.entries.forEach { reader -> assertFalse(storedPassiveReaderMatches(it, reader)) }
        }
    }
}
