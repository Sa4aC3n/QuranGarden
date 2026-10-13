package com.qurangarden.app.data

import androidx.room.withTransaction
import com.qurangarden.core.learning.LearningExerciseResult
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.BackupExerciseAttempt
import com.qurangarden.core.sync.FamilySnapshot
import com.qurangarden.core.sync.SyncStamp
import com.qurangarden.core.sync.backup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.coroutines.coroutineContext

/** Durable practice only. This never changes mastery, awards or parent-confirmed recall evidence. */
class ExerciseAttemptRepository(private val database: QuranGardenDatabase) {
    private val dao = database.exerciseAttemptDao()

    /** Fresh child/session/foreground authorization is enforced by the caller's transaction guard. */
    suspend fun record(result: LearningExerciseResult, catalog: QuranCatalog,
        commitGuard: () -> Unit = {}): Boolean = withContext(Dispatchers.IO) {
        val provisional = result.backup(SyncStamp(0, "00000000-0000-0000-0000-000000000000", result.occurredAt.toEpochMilli()))
            .validateAgainst(catalog)
        database.withTransaction {
            checkMutation(commitGuard)
            val child = checkNotNull(database.dao().getChild(provisional.childId)) { "Child no longer exists." }
            require(provisional.occurredAtMillis >= child.createdAtMillis) { "Exercise cannot precede its owning child." }
            require(!dao.conflictingIdentity(provisional.exerciseId, provisional.childId)) {
                "An exercise cannot reuse another evidence kind or a deleted identity."
            }
            val existing = dao.get(provisional.exerciseId)
            if (existing != null) {
                require(existing.toBackup(provisional.stamp) == provisional) { "Exercise identity has different practice evidence." }
                checkMutation(commitGuard)
                return@withTransaction false
            }
            require(dao.count() < FamilySnapshot.MAX_EXERCISE_ATTEMPTS) { "Exercise history limit reached." }
            dao.insert(provisional.toEntity())
            checkMutation(commitGuard)
            true
        }
    }

    suspend fun list(childId: String): List<BackupExerciseAttempt> = withContext(Dispatchers.IO) {
        ChildId.parse(childId)
        database.withTransaction {
            val revisions = database.syncDao().revisions().filter { it.kind == "EXERCISE_ATTEMPT" && it.childId == childId }
                .associateBy { it.recordKey }
            dao.list(childId).map { row ->
                val revision = checkNotNull(revisions[row.exerciseId]) { "Practice result has no sync revision." }
                check(!revision.deleted)
                row.toBackup(SyncStamp(revision.counter, revision.deviceId, revision.updatedAtMillis)).validate()
            }
        }
    }

    private suspend fun checkMutation(commitGuard: () -> Unit) {
        coroutineContext.ensureActive(); commitGuard(); coroutineContext.ensureActive()
    }
}

fun ExerciseAttemptEntity.toBackup(stamp: SyncStamp) = BackupExerciseAttempt(exerciseId, childId,
    sessionId, kind, surah, startAyah, endAyah, correctItems, totalItems, assisted, selfReported,
    audioRequested, selectedChoiceId, readExerciseAyahs(orderedAyahs), occurredAtMillis, stamp)

fun BackupExerciseAttempt.toEntity() = ExerciseAttemptEntity().also {
    it.exerciseId = exerciseId; it.childId = childId; it.sessionId = sessionId; it.kind = kind
    it.surah = surah; it.startAyah = startAyah; it.endAyah = endAyah
    it.correctItems = correctItems; it.totalItems = totalItems; it.assisted = assisted
    it.selfReported = selfReported; it.audioRequested = audioRequested; it.selectedChoiceId = selectedChoiceId
    it.orderedAyahs = writeExerciseAyahs(orderedAyahs); it.occurredAtMillis = occurredAtMillis
}

fun readExerciseAyahs(value: String): List<AyahKey> {
    require(value.length <= 1024)
    val array = JSONArray(value)
    require(array.length() <= BackupExerciseAttempt.MAX_ORDERED_AYAHS)
    return List(array.length()) { index ->
        val entry = array.getJSONArray(index); require(entry.length() == 2)
        fun integer(position: Int): Int {
            val number = entry.get(position)
            require(number is Int || number is Long) { "Exercise references must be exact integers." }
            val value = (number as Number).toLong()
            require(value in Int.MIN_VALUE..Int.MAX_VALUE)
            return value.toInt()
        }
        AyahKey(integer(0), integer(1))
    }
}

fun writeExerciseAyahs(values: List<AyahKey>): String {
    require(values.size <= BackupExerciseAttempt.MAX_ORDERED_AYAHS)
    return JSONArray().apply { values.forEach { put(JSONArray().put(it.surah).put(it.ayah)) } }.toString()
}
