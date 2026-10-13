package com.qurangarden.core.learning

import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class LearningExercisesTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val otherChild = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val nonce = UUID.fromString("32345678-abcd-4abc-8def-123456789abc")
    private val now = Instant.parse("2026-10-12T10:00:00Z")
    private val age = AgeBand.AGES_10_TO_12

    // Explicitly secular test fixtures. These strings are never production religious content.
    private fun catalog(
        firstSurah: List<String> = listOf("river maple willow", "sun meadow pine", "cloud garden hill", "rain lake oak", "wind valley ash"),
        otherText: (Int) -> String = { "secular orchard station $it" },
    ): QuranCatalog {
        val surahs = (1..114).map { SurahInfo(it, "Secular label $it", "Test label $it", if (it == 1) firstSurah.size else 1) }
        val verses = firstSurah.mapIndexed { index, text -> QuranVerse(AyahKey(1, index + 1), text) } +
            (2..114).map { QuranVerse(AyahKey(it, 1), otherText(it)) }
        return QuranCatalog(surahs, verses)
    }

    private fun target(kind: LearningExerciseKind, ayah: Int = 1, end: Int = ayah) =
        LearningExerciseTarget(child, nonce, kind, AyahKey(1, ayah), end)

    private fun ready(target: LearningExerciseTarget, source: QuranCatalog = catalog(), ageBand: AgeBand = age): LearningExerciseSession =
        (LearningExercises.prepare(target, source, ageBand) as LearningExercisePreparation.Ready).session

    private fun LearningExerciseSession.act(action: LearningExerciseAction) = dispatch(child, challenge.target.exerciseId, action)

    private fun unavailable(target: LearningExerciseTarget, source: QuranCatalog = catalog(), ageBand: AgeBand = age): LearningExerciseUnavailableReason =
        (LearningExercises.prepare(target, source, ageBand) as LearningExercisePreparation.Unavailable).reason

    @Test fun unicodeWordsRetainWhitespaceCombiningMarksAndCompleteSurrogatePairs() {
        val original = "  cafe\u0301\u2009\uD801\uDC28river\u00a0same\t\u06d6\u2003stop  "
        val words = CanonicalExerciseWords.spans(original)
        assertEquals(listOf("cafe\u0301", "\uD801\uDC28river", "same", "stop"), words.map { it.text })
        words.forEachIndexed { index, word ->
            assertEquals(index, word.index)
            assertEquals(original.substring(word.start, word.endExclusive), word.text)
            assertFalse(Character.isLowSurrogate(original[word.start]))
            assertFalse(Character.isHighSurrogate(original[word.endExclusive - 1]))
        }
        assertEquals(original, ready(target(LearningExerciseKind.PROGRESSIVE_HIDE), catalog(listOf(original))).challenge.originalText)
    }

    @Test fun punctuationOnlySourceIsUnavailableInsteadOfInventingWords() {
        assertEquals(LearningExerciseUnavailableReason.NO_WORDS,
            unavailable(target(LearningExerciseKind.COMPLETE_AYAH), catalog(listOf("\u06d6 123 !"))))
    }

    @Test fun identityIsDeterministicAndIncludesChildSessionKindAndRange() {
        val original = target(LearningExerciseKind.COMPLETE_AYAH)
        assertEquals(original.exerciseId, original.copy().exerciseId)
        assertEquals(57, original.exerciseId.length)
        assertNotEquals(original.exerciseId, original.copy(childId = otherChild).exerciseId)
        assertNotEquals(original.exerciseId, original.copy(sessionId = UUID.randomUUID()).exerciseId)
        assertNotEquals(original.exerciseId, original.copy(kind = LearningExerciseKind.PROGRESSIVE_HIDE).exerciseId)
        assertNotEquals(original.exerciseId, original.copy(ayah = AyahKey(1, 2), endAyah = 2).exerciseId)
    }

    @Test fun identicalInputProducesSameChoicesMissingPositionAndHideSequence() {
        val first = ready(target(LearningExerciseKind.COMPLETE_AYAH))
        val second = ready(target(LearningExerciseKind.COMPLETE_AYAH))
        assertEquals(first.challenge.choices, second.challenge.choices)
        assertEquals(first.challenge.missingWordIndex, second.challenge.missingWordIndex)
        var hiddenOne = ready(target(LearningExerciseKind.PROGRESSIVE_HIDE))
        var hiddenTwo = ready(target(LearningExerciseKind.PROGRESSIVE_HIDE))
        repeat(3) {
            hiddenOne = hiddenOne.act(LearningExerciseAction.HideMoreWords)
            hiddenTwo = hiddenTwo.act(LearningExerciseAction.HideMoreWords)
            assertEquals(hiddenOne.hiddenWordIndices, hiddenTwo.hiddenWordIndices)
        }
    }

    @Test fun invalidStructuralRangesAreRejectedBeforePreparation() {
        assertThrows(IllegalArgumentException::class.java) { target(LearningExerciseKind.COMPLETE_AYAH, end = 2) }
        assertThrows(IllegalArgumentException::class.java) { target(LearningExerciseKind.ARRANGE_AYAHS) }
        assertThrows(IllegalArgumentException::class.java) { target(LearningExerciseKind.ARRANGE_AYAHS, end = 1000) }
        assertThrows(IllegalArgumentException::class.java) { target(LearningExerciseKind.NEXT_AYAH, ayah = 2, end = 1) }
    }

    @Test fun sourceBoundsNeverCrossIntoAnotherSurah() {
        assertEquals(LearningExerciseUnavailableReason.NO_NEXT_AYAH,
            unavailable(target(LearningExerciseKind.NEXT_AYAH, ayah = 5)))
        assertEquals(LearningExerciseUnavailableReason.MISSING_CANONICAL_AYAH,
            unavailable(target(LearningExerciseKind.COMPLETE_AYAH, ayah = 6)))
        assertEquals(LearningExerciseUnavailableReason.MISSING_CANONICAL_AYAH,
            unavailable(target(LearningExerciseKind.ARRANGE_AYAHS, end = 6)))
    }

    @Test fun nextAyahAnswerIsExactCanonicalNextText() {
        val source = catalog()
        val session = ready(target(LearningExerciseKind.NEXT_AYAH, ayah = 2), source)
        val answer = session.challenge.choices.single { it.id == session.challenge.correctChoiceId }
        assertEquals(AyahKey(1, 3), answer.sourceAyah)
        assertEquals(source.verse(AyahKey(1, 3))!!.arabic, answer.text)
        assertFalse(session.challenge.choices.any { it.sourceAyah == AyahKey(1, 2) })
    }

    @Test fun duplicatePublisherWordsProduceOneUnambiguousChoiceAndKeepTheSelectedOccurrence() {
        val source = catalog(listOf("river river willow river"))
        val session = ready(target(LearningExerciseKind.COMPLETE_AYAH), source)
        val challenge = session.challenge
        val missing = challenge.words.single { it.index == challenge.missingWordIndex }
        val answer = challenge.choices.single { it.id == challenge.correctChoiceId }
        assertEquals(missing.text, answer.text)
        assertEquals(missing.index, answer.sourceWordIndex)
        assertEquals(AyahKey(1, 1), answer.sourceAyah)
        assertEquals(challenge.choices.size, challenge.choices.map { it.text }.distinct().size)
        assertEquals(setOf(missing.index), session.hiddenWordIndices)
    }

    @Test fun allChoicesAreExactAttributableSourceTokensOrOriginalVerses() {
        val source = catalog()
        for (kind in listOf(LearningExerciseKind.COMPLETE_AYAH, LearningExerciseKind.NEXT_AYAH, LearningExerciseKind.AUDIO_MATCH)) {
            ready(target(kind), source).challenge.choices.forEach { choice ->
                val original = source.verse(choice.sourceAyah)!!.arabic
                if (choice.sourceWordIndex == null) assertEquals(original, choice.text)
                else assertEquals(CanonicalExerciseWords.spans(original)[choice.sourceWordIndex].text, choice.text)
            }
        }
    }

    @Test fun identicalTextIsNeverAnIncorrectVerseDistractor() {
        val source = catalog(listOf("river willow", "lake pine", "lake pine", "cloud ash"))
        val session = ready(target(LearningExerciseKind.NEXT_AYAH), source)
        val answerText = session.challenge.answerText
        assertEquals(1, session.challenge.choices.count { it.text == answerText })
        assertEquals(session.challenge.choices.size, session.challenge.choices.map { it.text }.distinct().size)
    }

    @Test fun noUniqueSourceDistractorsFailsClosed() {
        val source = catalog(listOf("repeat repeat", "repeat repeat")) { "repeat repeat" }
        assertEquals(LearningExerciseUnavailableReason.INSUFFICIENT_DISTINCT_CHOICES,
            unavailable(target(LearningExerciseKind.COMPLETE_AYAH), source))
        assertEquals(LearningExerciseUnavailableReason.INSUFFICIENT_DISTINCT_CHOICES,
            unavailable(target(LearningExerciseKind.NEXT_AYAH), source))
        assertEquals(LearningExerciseUnavailableReason.INSUFFICIENT_DISTINCT_CHOICES,
            unavailable(target(LearningExerciseKind.AUDIO_MATCH), source))
    }

    @Test fun ageBandsBoundChoiceCountWithoutChangingOriginalText() {
        val source = catalog()
        for ((band, count) in listOf(AgeBand.AGES_4_TO_6 to 2, AgeBand.AGES_7_TO_9 to 3,
            AgeBand.AGES_10_TO_12 to 4, AgeBand.AGES_13_AND_UP to 4)) {
            val session = ready(target(LearningExerciseKind.COMPLETE_AYAH), source, band)
            assertEquals(count, session.challenge.choices.size)
            assertEquals(source.verse(AyahKey(1, 1))!!.arabic, session.challenge.originalText)
        }
    }

    @Test fun ageBandsBoundOrderingLengthWithoutTruncatingTheRequestedRange() {
        assertEquals(LearningExerciseUnavailableReason.ORDERING_RANGE_TOO_LARGE,
            unavailable(target(LearningExerciseKind.ARRANGE_AYAHS, end = 3), ageBand = AgeBand.AGES_4_TO_6))
        assertEquals(3, ready(target(LearningExerciseKind.ARRANGE_AYAHS, end = 3), ageBand = AgeBand.AGES_7_TO_9).challenge.correctOrder.size)
        assertEquals(5, ready(target(LearningExerciseKind.ARRANGE_AYAHS, end = 5), ageBand = AgeBand.AGES_13_AND_UP).challenge.correctOrder.size)
    }

    @Test fun identicalVerseTextsCannotCreateAnAmbiguousOrderingExercise() {
        assertEquals(LearningExerciseUnavailableReason.AMBIGUOUS_ORDERING_TEXT,
            unavailable(target(LearningExerciseKind.ARRANGE_AYAHS, end = 2), catalog(listOf("same original", "same original"))))
    }

    @Test fun orderingStartsShuffledAndOnlyIncludesItsContiguousCanonicalRange() {
        val session = ready(target(LearningExerciseKind.ARRANGE_AYAHS, ayah = 2, end = 4))
        val canonical = listOf(AyahKey(1, 2), AyahKey(1, 3), AyahKey(1, 4))
        assertEquals(canonical, session.challenge.correctOrder)
        assertEquals(canonical.toSet(), session.challenge.choices.map { it.sourceAyah }.toSet())
        assertNotEquals(canonical, session.challenge.choices.map { it.sourceAyah })
    }

    @Test fun progressiveHidingIsMonotonicCappedAndSourcePreserving() {
        var session = ready(target(LearningExerciseKind.PROGRESSIVE_HIDE), ageBand = AgeBand.AGES_4_TO_6)
        val original = session.challenge.originalText
        var previous = emptySet<Int>()
        repeat(10) {
            session = session.act(LearningExerciseAction.HideMoreWords)
            assertTrue(session.hiddenWordIndices.containsAll(previous))
            assertTrue(session.hiddenWordCount <= session.challenge.words.size)
            assertEquals(original, session.challenge.originalText)
            previous = session.hiddenWordIndices
        }
        assertEquals(session.challenge.words.size, session.hiddenWordCount)
    }

    @Test fun progressiveSelfAssessmentNeedsAllWordsHiddenAndHelpClosed() {
        var session = ready(target(LearningExerciseKind.PROGRESSIVE_HIDE))
        assertThrows(IllegalArgumentException::class.java) { session.act(LearningExerciseAction.SelfAssess(true, now)) }
        repeat(session.challenge.words.size) { session = session.act(LearningExerciseAction.HideMoreWords) }
        session = session.act(LearningExerciseAction.ShowHelp)
        assertThrows(IllegalArgumentException::class.java) { session.act(LearningExerciseAction.SelfAssess(true, now)) }
        session = session.act(LearningExerciseAction.HideHelp).act(LearningExerciseAction.SelfAssess(true, now))
        assertTrue(session.result!!.selfReported)
        assertTrue(session.result!!.assisted)
        assertTrue(session.result!!.allCorrect)
    }

    @Test fun revealingHelpRestoresOnlyVisibilityAndAssistanceRemainsSticky() {
        val initial = ready(target(LearningExerciseKind.COMPLETE_AYAH))
        val helped = initial.act(LearningExerciseAction.ShowHelp)
        assertTrue(helped.hiddenWordIndices.isEmpty())
        val hiddenAgain = helped.act(LearningExerciseAction.HideHelp)
        assertEquals(initial.hiddenWordIndices, hiddenAgain.hiddenWordIndices)
        assertTrue(hiddenAgain.assisted)
        assertFalse(initial.assisted)
    }

    @Test fun choiceSelectionAloneNeverCompletesOrProducesAResult() {
        val session = ready(target(LearningExerciseKind.COMPLETE_AYAH))
            .let { it.act(LearningExerciseAction.SelectChoice(it.challenge.correctChoiceId!!)) }
        assertEquals(LearningExerciseStatus.ACTIVE, session.status)
        assertNull(session.result)
    }

    @Test fun checkingCorrectAndWrongChoicesRecordsPracticeOnly() {
        for (correct in listOf(true, false)) {
            val session = ready(target(LearningExerciseKind.COMPLETE_AYAH))
            val choice = if (correct) session.challenge.correctChoiceId!!
                else session.challenge.choices.first { it.id != session.challenge.correctChoiceId }.id
            val completed = session.act(LearningExerciseAction.SelectChoice(choice)).act(LearningExerciseAction.Submit(now))
            assertEquals(LearningExerciseStatus.COMPLETE, completed.status)
            assertEquals(if (correct) 1 else 0, completed.result!!.correctItems)
            assertEquals(1, completed.result!!.totalItems)
            assertEquals(child, completed.result!!.target.childId)
            assertEquals(now, completed.result!!.occurredAt)
            assertFalse(completed.result!!.selfReported)
            assertFalse(completed.result!!.audioRequested)
        }
    }

    @Test fun audioChoiceCannotBeSubmittedWithoutAnExplicitAudioRequest() {
        val initial = ready(target(LearningExerciseKind.AUDIO_MATCH))
        assertEquals(AyahKey(1, 1), initial.challenge.audioAyah)
        assertThrows(IllegalArgumentException::class.java) {
            initial.act(LearningExerciseAction.SelectChoice(initial.challenge.correctChoiceId!!))
        }
        assertThrows(IllegalArgumentException::class.java) { initial.act(LearningExerciseAction.Submit(now)) }
        val requested = initial.act(LearningExerciseAction.RequestAudio)
        assertNull(requested.result)
        assertEquals(LearningExerciseStatus.ACTIVE, requested.status)
        val complete = requested.act(LearningExerciseAction.SelectChoice(requested.challenge.correctChoiceId!!))
            .act(LearningExerciseAction.Submit(now))
        assertTrue(complete.result!!.audioRequested)
        assertTrue(complete.result!!.allCorrect)
    }

    @Test fun completedResultsCannotBeChangedByRepeatedOrDifferentActions() {
        val initial = ready(target(LearningExerciseKind.COMPLETE_AYAH))
        val complete = initial.act(LearningExerciseAction.SelectChoice(initial.challenge.correctChoiceId!!))
            .act(LearningExerciseAction.Submit(now))
        for (action in listOf(LearningExerciseAction.Submit(now.plusSeconds(60)), LearningExerciseAction.ShowHelp,
            LearningExerciseAction.Cancel, LearningExerciseAction.SelectChoice("unknown"))) {
            assertSame(complete, complete.act(action))
            assertSame(complete.result, complete.act(action).result)
        }
    }

    @Test fun otherChildOrStaleExerciseRequestIsIgnored() {
        val session = ready(target(LearningExerciseKind.COMPLETE_AYAH))
        assertSame(session, session.dispatch(otherChild, session.challenge.target.exerciseId, LearningExerciseAction.ShowHelp))
        assertSame(session, session.dispatch(child, "old exercise", LearningExerciseAction.ShowHelp))
        val newer = ready(session.challenge.target.copy(sessionId = UUID.randomUUID()))
        assertSame(newer, newer.dispatch(child, session.challenge.target.exerciseId, LearningExerciseAction.ShowHelp))
    }

    @Test fun cancelledSessionsNeverProduceResultsOrAcceptDelayedActions() {
        val cancelled = ready(target(LearningExerciseKind.AUDIO_MATCH)).act(LearningExerciseAction.Cancel)
        assertEquals(LearningExerciseStatus.CANCELLED, cancelled.status)
        assertNull(cancelled.result)
        assertSame(cancelled, cancelled.act(LearningExerciseAction.RequestAudio))
        assertSame(cancelled, cancelled.act(LearningExerciseAction.Submit(now)))
    }

    @Test fun unknownChoicesAndOutOfRangeOrDuplicateOrderingAreRejected() {
        val choice = ready(target(LearningExerciseKind.COMPLETE_AYAH))
        assertThrows(IllegalArgumentException::class.java) { choice.act(LearningExerciseAction.SelectChoice("invented")) }
        val ordering = ready(target(LearningExerciseKind.ARRANGE_AYAHS, end = 2))
        assertThrows(IllegalArgumentException::class.java) { ordering.act(LearningExerciseAction.AppendAyah(AyahKey(1, 3))) }
        val one = ordering.act(LearningExerciseAction.AppendAyah(AyahKey(1, 1)))
        assertThrows(IllegalArgumentException::class.java) { one.act(LearningExerciseAction.AppendAyah(AyahKey(1, 1))) }
    }

    @Test fun incompleteOrderingCannotBeSubmittedAndUndoDoesNotMutateEarlierState() {
        val initial = ready(target(LearningExerciseKind.ARRANGE_AYAHS, end = 3))
        val first = initial.act(LearningExerciseAction.AppendAyah(AyahKey(1, 2)))
        assertThrows(IllegalArgumentException::class.java) { first.act(LearningExerciseAction.Submit(now)) }
        assertTrue(first.act(LearningExerciseAction.UndoLastAyah).ordering.isEmpty())
        assertEquals(listOf(AyahKey(1, 2)), first.ordering)
        assertTrue(initial.ordering.isEmpty())
    }

    @Test fun orderingScoresActualPositionsAndKeepsSubmittedOrder() {
        var session = ready(target(LearningExerciseKind.ARRANGE_AYAHS, end = 3))
        val order = listOf(AyahKey(1, 2), AyahKey(1, 1), AyahKey(1, 3))
        order.forEach { session = session.act(LearningExerciseAction.AppendAyah(it)) }
        session = session.act(LearningExerciseAction.Submit(now))
        assertEquals(1, session.result!!.correctItems)
        assertEquals(3, session.result!!.totalItems)
        assertEquals(order, session.result!!.orderedAyahs)
        assertFalse(session.result!!.allCorrect)
    }

    @Test fun correctlyOrderedRangeHasAllCorrectPracticePositions() {
        var session = ready(target(LearningExerciseKind.ARRANGE_AYAHS, end = 3))
        session.challenge.correctOrder.forEach { session = session.act(LearningExerciseAction.AppendAyah(it)) }
        session = session.act(LearningExerciseAction.Submit(now))
        assertTrue(session.result!!.allCorrect)
        assertEquals(3, session.result!!.correctItems)
    }

    @Test fun invalidCompletionTimeDoesNotCommitAResult() {
        val initial = ready(target(LearningExerciseKind.COMPLETE_AYAH))
        val selected = initial.act(LearningExerciseAction.SelectChoice(initial.challenge.correctChoiceId!!))
        assertThrows(IllegalArgumentException::class.java) { selected.act(LearningExerciseAction.Submit(Instant.EPOCH.minusNanos(1))) }
        assertThrows(IllegalArgumentException::class.java) { selected.act(LearningExerciseAction.Submit(Instant.MAX)) }
        assertEquals(LearningExerciseStatus.ACTIVE, selected.status)
        assertNull(selected.result)
    }

    @Test fun challengeStateAndResultCollectionsCannotBeMutated() {
        val initial = ready(target(LearningExerciseKind.ARRANGE_AYAHS, end = 2))
        assertThrows(UnsupportedOperationException::class.java) { (initial.challenge.choices as MutableList<LearningExerciseChoice>).clear() }
        assertThrows(UnsupportedOperationException::class.java) { (initial.challenge.correctOrder as MutableList<AyahKey>).clear() }
        var session = initial
        session.challenge.correctOrder.forEach { session = session.act(LearningExerciseAction.AppendAyah(it)) }
        assertThrows(UnsupportedOperationException::class.java) { (session.ordering as MutableList<AyahKey>).clear() }
        session = session.act(LearningExerciseAction.Submit(now))
        assertThrows(UnsupportedOperationException::class.java) { (session.result!!.orderedAyahs as MutableList<AyahKey>).clear() }
    }
}
