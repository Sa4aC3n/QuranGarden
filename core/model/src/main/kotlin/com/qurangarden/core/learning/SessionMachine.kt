package com.qurangarden.core.learning

import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId

enum class QgmmStep { WHY, LISTEN, SEE, UNDERSTAND, REPEAT, PRACTICE, RECALL, CONNECT, VERIFY, COMPLETE }

data class SessionState(
    val childId: ChildId,
    val ayah: AyahKey,
    val step: QgmmStep,
    val meaningAvailable: Boolean,
    val recallSuccess: Boolean = false,
    val connectedRecall: Boolean = false,
    val parentConfirmed: Boolean = false,
) {
    init {
        require(step != QgmmStep.UNDERSTAND || meaningAvailable) { "Understanding requires verified meaning content." }
        require(step != QgmmStep.CONNECT || recallSuccess) { "Connecting requires successful recall." }
        require(step != QgmmStep.VERIFY || (recallSuccess && connectedRecall)) {
            "Verification requires successful linked recall."
        }
        require(step != QgmmStep.COMPLETE || (recallSuccess && connectedRecall && parentConfirmed)) {
            "Completion requires recall, linking and parent verification."
        }
    }
}

data class SessionEvidence(
    val recallSuccess: Boolean = false,
    val connectedRecall: Boolean = false,
    val parentConfirmed: Boolean = false,
)

object SessionMachine {
    fun start(childId: ChildId, ayah: AyahKey, meaningAvailable: Boolean): SessionState =
        SessionState(childId, ayah, QgmmStep.WHY, meaningAvailable)

    fun advance(state: SessionState, evidence: SessionEvidence = SessionEvidence()): SessionState = when (state.step) {
        QgmmStep.WHY -> state.copy(step = QgmmStep.LISTEN)
        QgmmStep.LISTEN -> state.copy(step = QgmmStep.SEE)
        QgmmStep.SEE -> state.copy(step = if (state.meaningAvailable) QgmmStep.UNDERSTAND else QgmmStep.REPEAT)
        QgmmStep.UNDERSTAND -> state.copy(step = QgmmStep.REPEAT)
        QgmmStep.REPEAT -> state.copy(step = QgmmStep.PRACTICE)
        QgmmStep.PRACTICE -> state.copy(step = QgmmStep.RECALL)
        QgmmStep.RECALL -> if (evidence.recallSuccess) state.copy(step = QgmmStep.CONNECT, recallSuccess = true) else state
        QgmmStep.CONNECT -> if (evidence.connectedRecall) state.copy(step = QgmmStep.VERIFY, connectedRecall = true)
            else state.copy(step = QgmmStep.RECALL, recallSuccess = false, connectedRecall = false)
        QgmmStep.VERIFY -> if (evidence.parentConfirmed) state.copy(step = QgmmStep.COMPLETE, parentConfirmed = true) else state
        QgmmStep.COMPLETE -> state
    }
}
