package com.qurangarden.app.data

import androidx.room.withTransaction
import com.qurangarden.core.model.ChildId
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface GardenCustomizationWriteResult {
    val selectedRuleId: String?
    data class Saved(override val selectedRuleId: String?) : GardenCustomizationWriteResult
    data class Rejected(override val selectedRuleId: String?) : GardenCustomizationWriteResult
}

/** A decoration choice cannot create an unlock, progress or reward. */
class GardenCustomizationRepository(private val database: QuranGardenDatabase) {
    /** A stale display choice cannot turn valid family storage into a fatal storage failure. */
    suspend fun trySelectCustomization(childId: String, ruleId: String?, at: Instant,
        commitGuard: () -> Unit): GardenCustomizationWriteResult = try {
        GardenCustomizationWriteResult.Saved(selectCustomization(childId, ruleId, at, commitGuard))
    } catch (_: IllegalArgumentException) {
        // selectCustomization has already rolled back. Re-read the durable choice under the
        // same authorization guard; cancellation, revoked access and storage failures propagate.
        GardenCustomizationWriteResult.Rejected(customization(childId, commitGuard))
    }

    suspend fun customization(childId: String, commitGuard: () -> Unit = {}): String? = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        database.withTransaction {
            checkGuard(commitGuard)
            checkNotNull(database.dao().getChild(childId)) { "Child no longer exists." }
            val selected = database.gardenCustomizationDao().selection(childId)?.selectedRuleId
            validateChoice(childId, selected)
            checkGuard(commitGuard)
            selected
        }
    }

    suspend fun selectCustomization(childId: String, ruleId: String?, at: Instant,
        commitGuard: () -> Unit): String? = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        require(at >= Instant.EPOCH && at <= Instant.ofEpochMilli(Long.MAX_VALUE) && at.nano % 1_000_000 == 0)
        val time = at.toEpochMilli()
        database.withTransaction {
            checkGuard(commitGuard)
            val child = checkNotNull(database.dao().getChild(childId)) { "Child no longer exists." }
            require(time >= child.createdAtMillis)
            validateChoice(childId, ruleId)
            val dao = database.gardenCustomizationDao()
            val current = dao.selection(childId)
            if (current == null) dao.insert(GardenCustomizationEntity().also {
                it.childId = childId; it.selectedRuleId = ruleId; it.updatedAtMillis = time
            }) else {
                require(time >= current.updatedAtMillis)
                require(time != current.updatedAtMillis || current.selectedRuleId == ruleId) {
                    "The same customization revision cannot change its payload."
                }
                if (current.selectedRuleId != ruleId || current.updatedAtMillis != time)
                    check(dao.update(childId, ruleId, time) == 1)
            }
            checkGuard(commitGuard)
            ruleId
        }
    }

    private fun validateChoice(childId: String, ruleId: String?) {
        if (ruleId == null) return
        require(ruleId in setOf("verified-ayahs-1", "verified-ayahs-3", "verified-ayahs-5", "verified-ayahs-10", "verified-ayahs-25"))
        require(database.dao().listUnlocks(childId).any { it.ruleId == ruleId }) { "Decoration has not been earned by this child." }
    }
    private suspend fun checkGuard(guard: () -> Unit) {
        currentCoroutineContext().ensureActive(); guard(); currentCoroutineContext().ensureActive()
    }
}
