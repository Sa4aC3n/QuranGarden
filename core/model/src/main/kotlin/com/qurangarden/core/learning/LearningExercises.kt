package com.qurangarden.core.learning

import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import java.security.MessageDigest
import java.time.Instant
import java.util.Collections
import java.util.UUID

/** Practice results never establish recitation, parent confirmation or individual-ayah mastery. */
enum class LearningExerciseKind {
    PROGRESSIVE_HIDE, COMPLETE_AYAH, NEXT_AYAH, ARRANGE_AYAHS, AUDIO_MATCH,
}

data class LearningExerciseTarget(
    val childId: ChildId,
    val sessionId: UUID,
    val kind: LearningExerciseKind,
    val ayah: AyahKey,
    val endAyah: Int = ayah.ayah,
) {
    init {
        require(endAyah >= ayah.ayah && endAyah.toLong() - ayah.ayah < MAX_RANGE_SIZE)
        require(if (kind == LearningExerciseKind.ARRANGE_AYAHS) endAyah > ayah.ayah else endAyah == ayah.ayah) {
            "Ordering needs a contiguous range; other practice types target one ayah."
        }
    }

    val exerciseId: String get() = "exercise-" + exerciseDigest(
        "$childId:$sessionId:${kind.name}:${ayah.surah}:${ayah.ayah}:$endAyah",
    ).take(48)

    companion object { const val MAX_RANGE_SIZE = 40 }
}

data class LearningExercisePolicy(val choiceCount: Int, val orderingAyahLimit: Int, val hideStep: Int) {
    companion object {
        fun forAge(ageBand: AgeBand): LearningExercisePolicy = when (ageBand) {
            AgeBand.AGES_4_TO_6 -> LearningExercisePolicy(2, 2, 1)
            AgeBand.AGES_7_TO_9 -> LearningExercisePolicy(3, 3, 1)
            AgeBand.AGES_10_TO_12 -> LearningExercisePolicy(4, 4, 2)
            AgeBand.AGES_13_AND_UP -> LearningExercisePolicy(4, 5, 2)
        }
    }
}

/** UTF-16 offsets always bound complete code points; text includes the publisher's diacritics. */
data class ExerciseWordSpan(val index: Int, val start: Int, val endExclusive: Int, val text: String)

/** Splits display positions only: it never normalizes, trims or regenerates source text. */
object CanonicalExerciseWords {
    fun spans(original: String): List<ExerciseWordSpan> {
        val words = ArrayList<ExerciseWordSpan>()
        var cursor = 0
        while (cursor < original.length) {
            val start = cursor
            val whitespace = isWhitespace(original.codePointAt(cursor))
            do {
                cursor += Character.charCount(original.codePointAt(cursor))
            } while (cursor < original.length && isWhitespace(original.codePointAt(cursor)) == whitespace)
            if (!whitespace) {
                val text = original.substring(start, cursor)
                // Standalone publisher pause marks remain visible, rather than becoming "words".
                if (text.codePoints().anyMatch { Character.isLetter(it) }) {
                    words += ExerciseWordSpan(words.size, start, cursor, text)
                }
            }
        }
        return immutableExerciseList(words)
    }

    private fun isWhitespace(codePoint: Int): Boolean =
        Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
}

/** Every choice is an exact whole verse or an exact token with an attributable catalog position. */
data class LearningExerciseChoice(
    val id: String,
    val sourceAyah: AyahKey,
    val text: String,
    val sourceWordIndex: Int? = null,
)

class LearningExerciseChallenge internal constructor(
    val target: LearningExerciseTarget,
    val policy: LearningExercisePolicy,
    val originalText: String,
    words: List<ExerciseWordSpan>,
    choices: List<LearningExerciseChoice>,
    val missingWordIndex: Int?,
    internal val correctChoiceId: String?,
    correctOrder: List<AyahKey>,
    hideOrder: List<Int>,
    val audioAyah: AyahKey?,
) {
    val words: List<ExerciseWordSpan> = immutableExerciseList(words)
    val choices: List<LearningExerciseChoice> = immutableExerciseList(choices)
    val correctOrder: List<AyahKey> = immutableExerciseList(correctOrder)
    internal val hideOrder: List<Int> = immutableExerciseList(hideOrder)
    val answerText: String? get() = choices.firstOrNull { it.id == correctChoiceId }?.text
}

enum class LearningExerciseUnavailableReason {
    MISSING_CANONICAL_AYAH, NO_NEXT_AYAH, NO_WORDS, INSUFFICIENT_DISTINCT_CHOICES,
    ORDERING_RANGE_TOO_LARGE, AMBIGUOUS_ORDERING_TEXT,
}

sealed interface LearningExercisePreparation {
    data class Ready(val session: LearningExerciseSession) : LearningExercisePreparation
    data class Unavailable(val reason: LearningExerciseUnavailableReason) : LearningExercisePreparation
}

object LearningExercises {
    fun prepare(target: LearningExerciseTarget, catalog: QuranCatalog, ageBand: AgeBand): LearningExercisePreparation {
        fun unavailable(reason: LearningExerciseUnavailableReason) = LearningExercisePreparation.Unavailable(reason)
        val surah = catalog.surah(target.ayah.surah)
            ?: return unavailable(LearningExerciseUnavailableReason.MISSING_CANONICAL_AYAH)
        if (target.endAyah > surah.ayahCount) return unavailable(LearningExerciseUnavailableReason.MISSING_CANONICAL_AYAH)
        val verse = catalog.verse(target.ayah)
            ?: return unavailable(LearningExerciseUnavailableReason.MISSING_CANONICAL_AYAH)
        val policy = LearningExercisePolicy.forAge(ageBand)
        val words = CanonicalExerciseWords.spans(verse.arabic)
        val id = target.exerciseId
        var choices: List<LearningExerciseChoice> = emptyList()
        var missingWordIndex: Int? = null
        var correctChoiceId: String? = null
        var correctOrder: List<AyahKey> = emptyList()
        var audioAyah: AyahKey? = null

        when (target.kind) {
            LearningExerciseKind.PROGRESSIVE_HIDE -> {
                if (words.isEmpty()) return unavailable(LearningExerciseUnavailableReason.NO_WORDS)
            }
            LearningExerciseKind.COMPLETE_AYAH -> {
                if (words.isEmpty()) return unavailable(LearningExerciseUnavailableReason.NO_WORDS)
                val missing = words.minBy { exerciseDigest("$id:missing:${it.index}") }
                missingWordIndex = missing.index
                val answer = wordChoice(target.ayah, missing)
                correctChoiceId = answer.id
                val distractors = catalog.surahs.asSequence().flatMap { catalog.verses(it.number).asSequence() }
                    .flatMap { source -> CanonicalExerciseWords.spans(source.arabic).asSequence().map { wordChoice(source.key, it) } }
                    .filter { it.text != answer.text }.distinctBy { it.text }.take(MAX_DISTRACTOR_POOL)
                    .map { it to exerciseDigest("$id:distractor:${it.id}") }
                    .sortedBy { it.second }.take(policy.choiceCount - 1).map { it.first }.toList()
                if (distractors.isEmpty()) return unavailable(LearningExerciseUnavailableReason.INSUFFICIENT_DISTINCT_CHOICES)
                choices = shuffled(id, listOf(answer) + distractors)
            }
            LearningExerciseKind.NEXT_AYAH, LearningExerciseKind.AUDIO_MATCH -> {
                val answerKey = if (target.kind == LearningExerciseKind.NEXT_AYAH) {
                    if (target.ayah.ayah >= surah.ayahCount) return unavailable(LearningExerciseUnavailableReason.NO_NEXT_AYAH)
                    AyahKey(target.ayah.surah, target.ayah.ayah + 1)
                } else target.ayah
                val answerVerse = catalog.verse(answerKey)
                    ?: return unavailable(LearningExerciseUnavailableReason.MISSING_CANONICAL_AYAH)
                val answer = verseChoice(answerVerse.key, answerVerse.arabic)
                correctChoiceId = answer.id
                if (target.kind == LearningExerciseKind.AUDIO_MATCH) audioAyah = answerKey
                val distractors = catalog.surahs.asSequence().flatMap { catalog.verses(it.number).asSequence() }
                    .filter { it.key != answerKey && it.arabic != answer.text &&
                        (target.kind != LearningExerciseKind.NEXT_AYAH || it.key != target.ayah) }
                    .distinctBy { it.arabic }.take(MAX_DISTRACTOR_POOL)
                    .map { verseChoice(it.key, it.arabic) }
                    .map { it to exerciseDigest("$id:distractor:${it.id}") }
                    .sortedBy { it.second }.take(policy.choiceCount - 1).map { it.first }.toList()
                if (distractors.isEmpty()) return unavailable(LearningExerciseUnavailableReason.INSUFFICIENT_DISTINCT_CHOICES)
                choices = shuffled(id, listOf(answer) + distractors)
            }
            LearningExerciseKind.ARRANGE_AYAHS -> {
                if (target.endAyah - target.ayah.ayah + 1 > policy.orderingAyahLimit) {
                    return unavailable(LearningExerciseUnavailableReason.ORDERING_RANGE_TOO_LARGE)
                }
                correctOrder = (target.ayah.ayah..target.endAyah).map { AyahKey(target.ayah.surah, it) }
                val originals = correctOrder.map { key ->
                    val source = catalog.verse(key)
                        ?: return unavailable(LearningExerciseUnavailableReason.MISSING_CANONICAL_AYAH)
                    verseChoice(key, source.arabic)
                }
                if (originals.map { it.text }.distinct().size != originals.size) {
                    return unavailable(LearningExerciseUnavailableReason.AMBIGUOUS_ORDERING_TEXT)
                }
                choices = shuffled(id, originals)
                if (choices.map { it.sourceAyah } == correctOrder) choices = choices.drop(1) + choices.first()
            }
        }

        val challenge = LearningExerciseChallenge(target, policy, verse.arabic, words, choices,
            missingWordIndex, correctChoiceId, correctOrder,
            words.map { it.index }.sortedBy { exerciseDigest("$id:hide:$it") }, audioAyah)
        return LearningExercisePreparation.Ready(LearningExerciseSession.start(challenge))
    }

    private fun wordChoice(key: AyahKey, word: ExerciseWordSpan): LearningExerciseChoice =
        LearningExerciseChoice("word-${exerciseDigest(word.text)}", key, word.text, word.index)

    private fun verseChoice(key: AyahKey, text: String) =
        LearningExerciseChoice("ayah-${key.surah}-${key.ayah}", key, text)

    private fun shuffled(id: String, options: List<LearningExerciseChoice>): List<LearningExerciseChoice> =
        options.sortedBy { exerciseDigest("$id:choice:${it.id}") }

    private const val MAX_DISTRACTOR_POOL = 128
}

enum class LearningExerciseStatus { ACTIVE, COMPLETE, CANCELLED }

sealed interface LearningExerciseAction {
    data object HideMoreWords : LearningExerciseAction
    data object ShowHelp : LearningExerciseAction
    data object HideHelp : LearningExerciseAction
    data object RequestAudio : LearningExerciseAction
    data class SelectChoice(val choiceId: String) : LearningExerciseAction
    data class AppendAyah(val ayah: AyahKey) : LearningExerciseAction
    data object UndoLastAyah : LearningExerciseAction
    data object ClearOrdering : LearningExerciseAction
    data class Submit(val occurredAt: Instant) : LearningExerciseAction
    data class SelfAssess(val succeeded: Boolean, val occurredAt: Instant) : LearningExerciseAction
    data object Cancel : LearningExerciseAction
}

/** Immutable practice evidence. [audioRequested] does not certify playback or listening. */
class LearningExerciseResult internal constructor(
    val target: LearningExerciseTarget,
    val correctItems: Int,
    val totalItems: Int,
    val assisted: Boolean,
    val selfReported: Boolean,
    val audioRequested: Boolean,
    val selectedChoiceId: String?,
    orderedAyahs: List<AyahKey>,
    val occurredAt: Instant,
) {
    val exerciseId: String get() = target.exerciseId
    val orderedAyahs: List<AyahKey> = immutableExerciseList(orderedAyahs)
    val allCorrect: Boolean get() = correctItems == totalItems

    init {
        require(occurredAt >= Instant.EPOCH && occurredAt <= Instant.ofEpochMilli(Long.MAX_VALUE) &&
            occurredAt.nano % 1_000_000 == 0) { "Practice timestamps must be exact portable milliseconds." }
        require(totalItems in 1..5 && correctItems in 0..totalItems)
        require(selectedChoiceId == null || (selectedChoiceId.isNotBlank() && selectedChoiceId.length <= 128 &&
            selectedChoiceId.none(Char::isISOControl)))
        require(this.orderedAyahs.size <= 5 && this.orderedAyahs.distinct().size == this.orderedAyahs.size)
        when (target.kind) {
            LearningExerciseKind.PROGRESSIVE_HIDE -> require(selfReported && !audioRequested &&
                selectedChoiceId == null && this.orderedAyahs.isEmpty() && totalItems == 1)
            LearningExerciseKind.ARRANGE_AYAHS -> require(!selfReported && !audioRequested && selectedChoiceId == null &&
                totalItems == target.endAyah - target.ayah.ayah + 1 && this.orderedAyahs.size == totalItems &&
                this.orderedAyahs.all { it.surah == target.ayah.surah && it.ayah in target.ayah.ayah..target.endAyah } &&
                correctItems == this.orderedAyahs.withIndex().count { (index, key) -> key.ayah == target.ayah.ayah + index })
            else -> require(!selfReported && this.orderedAyahs.isEmpty() && selectedChoiceId != null && totalItems == 1 &&
                audioRequested == (target.kind == LearningExerciseKind.AUDIO_MATCH))
        }
    }

    override fun equals(other: Any?): Boolean = other is LearningExerciseResult && target == other.target &&
        correctItems == other.correctItems && totalItems == other.totalItems && assisted == other.assisted &&
        selfReported == other.selfReported && audioRequested == other.audioRequested &&
        selectedChoiceId == other.selectedChoiceId && orderedAyahs == other.orderedAyahs && occurredAt == other.occurredAt

    override fun hashCode(): Int = listOf(target, correctItems, totalItems, assisted, selfReported,
        audioRequested, selectedChoiceId, orderedAyahs, occurredAt).hashCode()

    companion object {
        /** Reconstructs structurally valid practice; the storage boundary must also validate its catalog references. */
        fun restore(target: LearningExerciseTarget, correctItems: Int, totalItems: Int, assisted: Boolean,
            selfReported: Boolean, audioRequested: Boolean, selectedChoiceId: String?, orderedAyahs: List<AyahKey>,
            occurredAt: Instant): LearningExerciseResult = LearningExerciseResult(target, correctItems, totalItems,
                assisted, selfReported, audioRequested, selectedChoiceId, orderedAyahs, occurredAt)
    }
}

/**
 * Pure child-scoped practice. A changed scope, cancelled request or completed result cannot be
 * replayed into a new session. Saving a result is the caller's guarded, idempotent responsibility.
 */
class LearningExerciseSession private constructor(
    val challenge: LearningExerciseChallenge,
    val status: LearningExerciseStatus,
    val hiddenWordCount: Int,
    val selectedChoiceId: String?,
    ordering: List<AyahKey>,
    val assisted: Boolean,
    val helpVisible: Boolean,
    val audioRequested: Boolean,
    val result: LearningExerciseResult?,
) {
    val ordering: List<AyahKey> = immutableExerciseList(ordering)
    val hiddenWordIndices: Set<Int> get() = Collections.unmodifiableSet(
        LinkedHashSet(if (helpVisible) emptyList() else when (challenge.target.kind) {
            LearningExerciseKind.PROGRESSIVE_HIDE -> challenge.hideOrder.take(hiddenWordCount)
            LearningExerciseKind.COMPLETE_AYAH -> listOfNotNull(challenge.missingWordIndex)
            else -> emptyList()
        }),
    )

    fun dispatch(childId: ChildId, exerciseId: String, action: LearningExerciseAction): LearningExerciseSession {
        if (childId != challenge.target.childId || exerciseId != challenge.target.exerciseId || status != LearningExerciseStatus.ACTIVE) return this
        return when (action) {
            LearningExerciseAction.Cancel -> update(status = LearningExerciseStatus.CANCELLED)
            LearningExerciseAction.ShowHelp -> update(assisted = true, helpVisible = true)
            LearningExerciseAction.HideHelp -> update(helpVisible = false)
            LearningExerciseAction.HideMoreWords -> {
                require(challenge.target.kind == LearningExerciseKind.PROGRESSIVE_HIDE)
                update(hiddenWordCount = (hiddenWordCount + challenge.policy.hideStep).coerceAtMost(challenge.words.size), helpVisible = false)
            }
            LearningExerciseAction.RequestAudio -> {
                require(challenge.target.kind == LearningExerciseKind.AUDIO_MATCH)
                update(audioRequested = true)
            }
            is LearningExerciseAction.SelectChoice -> {
                require(challenge.target.kind in CHOICE_KINDS && challenge.choices.any { it.id == action.choiceId })
                require(challenge.target.kind != LearningExerciseKind.AUDIO_MATCH || audioRequested)
                update(selectedChoiceId = action.choiceId)
            }
            is LearningExerciseAction.AppendAyah -> {
                require(challenge.target.kind == LearningExerciseKind.ARRANGE_AYAHS &&
                    action.ayah in challenge.correctOrder && action.ayah !in ordering)
                update(ordering = ordering + action.ayah)
            }
            LearningExerciseAction.UndoLastAyah -> {
                require(challenge.target.kind == LearningExerciseKind.ARRANGE_AYAHS)
                update(ordering = ordering.dropLast(1))
            }
            LearningExerciseAction.ClearOrdering -> {
                require(challenge.target.kind == LearningExerciseKind.ARRANGE_AYAHS)
                update(ordering = emptyList())
            }
            is LearningExerciseAction.Submit -> {
                require(challenge.target.kind != LearningExerciseKind.PROGRESSIVE_HIDE)
                if (challenge.target.kind == LearningExerciseKind.ARRANGE_AYAHS) {
                    require(ordering.size == challenge.correctOrder.size)
                    complete(ordering.zip(challenge.correctOrder).count { (selected, expected) -> selected == expected },
                        challenge.correctOrder.size, false, action.occurredAt)
                } else {
                    require(selectedChoiceId != null && (challenge.target.kind != LearningExerciseKind.AUDIO_MATCH || audioRequested))
                    complete(if (selectedChoiceId == challenge.correctChoiceId) 1 else 0, 1, false, action.occurredAt)
                }
            }
            is LearningExerciseAction.SelfAssess -> {
                require(challenge.target.kind == LearningExerciseKind.PROGRESSIVE_HIDE &&
                    hiddenWordCount == challenge.words.size && !helpVisible)
                complete(if (action.succeeded) 1 else 0, 1, true, action.occurredAt)
            }
        }
    }

    private fun complete(correct: Int, total: Int, selfReported: Boolean, occurredAt: Instant): LearningExerciseSession {
        require(occurredAt >= Instant.EPOCH && occurredAt <= Instant.ofEpochMilli(Long.MAX_VALUE))
        val result = LearningExerciseResult(challenge.target, correct, total, assisted, selfReported,
            audioRequested, selectedChoiceId, ordering, occurredAt)
        return update(status = LearningExerciseStatus.COMPLETE, result = result)
    }

    private fun update(
        status: LearningExerciseStatus = this.status,
        hiddenWordCount: Int = this.hiddenWordCount,
        selectedChoiceId: String? = this.selectedChoiceId,
        ordering: List<AyahKey> = this.ordering,
        assisted: Boolean = this.assisted,
        helpVisible: Boolean = this.helpVisible,
        audioRequested: Boolean = this.audioRequested,
        result: LearningExerciseResult? = this.result,
    ) = LearningExerciseSession(challenge, status, hiddenWordCount, selectedChoiceId, ordering,
        assisted, helpVisible, audioRequested, result)

    companion object {
        private val CHOICE_KINDS = setOf(LearningExerciseKind.COMPLETE_AYAH, LearningExerciseKind.NEXT_AYAH, LearningExerciseKind.AUDIO_MATCH)
        internal fun start(challenge: LearningExerciseChallenge) = LearningExerciseSession(
            challenge, LearningExerciseStatus.ACTIVE, 0, null, emptyList(), false, false, false, null,
        )
    }
}

private fun exerciseDigest(value: String): String = buildString(64) {
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).forEach { byte ->
        val value = byte.toInt() and 0xff
        append("0123456789abcdef"[value ushr 4])
        append("0123456789abcdef"[value and 15])
    }
}

private fun <T> immutableExerciseList(items: List<T>): List<T> = Collections.unmodifiableList(ArrayList(items))
