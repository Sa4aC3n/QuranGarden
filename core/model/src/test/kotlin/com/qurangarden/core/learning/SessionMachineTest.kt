package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import org.junit.Assert.*
import org.junit.Test

class SessionMachineTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private fun start(meaning: Boolean = false) = SessionMachine.start(child, AyahKey(1, 1), meaning)
    private fun recall(): SessionState {
        var state = start()
        while (state.step != QgmmStep.RECALL) state = SessionMachine.advance(state)
        return state
    }

    @Test fun onlyVerifiedMeaningAddsTheUnderstandingStep() {
        val see = SessionMachine.advance(SessionMachine.advance(start()))
        assertEquals(QgmmStep.SEE, see.step)
        assertEquals(QgmmStep.REPEAT, SessionMachine.advance(see).step)
        assertEquals(QgmmStep.UNDERSTAND, SessionMachine.advance(see.copy(meaningAvailable = true)).step)
    }

    @Test fun completionRequiresSuccessfulRecallLinkingAndParentConfirmation() {
        val recalling = recall()
        assertEquals(recalling, SessionMachine.advance(recalling))
        val connecting = SessionMachine.advance(recalling, SessionEvidence(recallSuccess = true))
        assertEquals(QgmmStep.RECALL, SessionMachine.advance(connecting).step)
        val verifying = SessionMachine.advance(connecting, SessionEvidence(connectedRecall = true))
        assertEquals(QgmmStep.VERIFY, verifying.step)
        assertEquals(verifying, SessionMachine.advance(verifying))
        val complete = SessionMachine.advance(verifying, SessionEvidence(parentConfirmed = true))
        assertEquals(QgmmStep.COMPLETE, complete.step)
        assertEquals(child, complete.childId)
        assertEquals(AyahKey(1, 1), complete.ayah)
        assertEquals(complete, SessionMachine.advance(complete))
    }

    @Test fun passiveAdvancesAndForgedIncompleteStateCannotFinish() {
        var state = start()
        repeat(30) { state = SessionMachine.advance(state) }
        assertEquals(QgmmStep.RECALL, state.step)
        assertFalse(state.parentConfirmed)
        assertThrows(IllegalArgumentException::class.java) { state.copy(step = QgmmStep.COMPLETE) }
        assertThrows(IllegalArgumentException::class.java) { state.copy(step = QgmmStep.CONNECT) }
        assertThrows(IllegalArgumentException::class.java) { state.copy(step = QgmmStep.VERIFY) }
        assertThrows(IllegalArgumentException::class.java) { state.copy(step = QgmmStep.UNDERSTAND) }
    }
}
