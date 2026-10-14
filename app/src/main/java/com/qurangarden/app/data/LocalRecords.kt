package com.qurangarden.app.data

import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.AyahProgress
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.learning.QgmmStep
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.audio.ChildAudioReaderSelection

data class ChildRecord(
    val id: String,
    val name: String,
    val ageBand: AgeBand,
    val createdAtMillis: Long,
    val dailyAyahs: Int = 3,
) {
    init {
        ChildId.parse(id)
        require(name.isNotBlank() && name.length <= 40) { "Use an alias of 1 to 40 characters." }
        require(dailyAyahs in 1..10) { "Daily quantity must be 1 to 10 ayahs." }
        require(createdAtMillis >= 0)
    }
}

/** Optional records remain absent for unconfigured legacy children. */
data class ChildConfiguration(
    val child: ChildRecord,
    val settings: ChildSettings?,
    val plan: MemorizationPlan?,
    val audioReaderSelection: ChildAudioReaderSelection? = null,
) {
    init {
        require(settings == null || settings.childId.toString() == child.id)
        require(plan == null || plan.childId.toString() == child.id)
        require(audioReaderSelection == null || audioReaderSelection.childId.toString() == child.id)
    }
}

data class SessionRecord(
    val childId: String,
    val surah: Int,
    val rangeStart: Int,
    val rangeEnd: Int,
    val step: String,
    val repeatIndex: Int = 0,
    val recallSuccess: Boolean = false,
    val linked: Boolean = false,
    val parentConfirmed: Boolean = false,
    val startedAtMillis: Long,
    val completedAtMillis: Long? = null,
    val textRevealed: Boolean = false,
) {
    init {
        ChildId.parse(childId)
        AyahKey(surah, rangeStart)
        AyahKey(surah, rangeEnd)
        require(rangeEnd >= rangeStart)
        val sessionStep = QgmmStep.valueOf(step)
        require(sessionStep != QgmmStep.COMPLETE || (recallSuccess && linked && parentConfirmed)) {
            "Completion requires recall, linking and parent verification."
        }
        require(sessionStep != QgmmStep.COMPLETE || completedAtMillis != null) {
            "Completion must have a durable recall timestamp."
        }
        require(sessionStep != QgmmStep.COMPLETE || !textRevealed) {
            "An assisted recall cannot complete the session."
        }
        require(completedAtMillis == null || completedAtMillis >= startedAtMillis)
        require(repeatIndex >= 0)
        require(startedAtMillis >= 0)
    }
}

data class RecallCommit(
    val applied: Boolean,
    val progress: AyahProgress,
    val gardenRuleIds: List<String>,
)
