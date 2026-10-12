package com.qurangarden.app.feature

import com.qurangarden.core.model.ChildId
import java.util.UUID

/** Only a new PIN installation shows these non-secret introductory pages. */
enum class FirstRunStep { WELCOME, PARENT_INTRO, PIN }

/** No profile exists until its final, guarded creation transaction commits. */
data class ChildProfileCreateRequest(val childId: String, val securityEpoch: Int, val requestId: String) {
    init {
        require(ChildId.parse(childId).toString() == childId) { "Use a canonical draft identity." }
        require(UUID.fromString(requestId).toString() == requestId) { "Use a canonical request identity." }
        require(securityEpoch >= 0)
    }

    /** Used both before save and inside the repository's live transaction guard. */
    fun canCommit(state: AppState, childId: String, securityEpoch: Int, requestId: String): Boolean =
        state.activeChildCreation == this && this.childId == childId &&
            this.securityEpoch == securityEpoch && this.requestId == requestId
}
