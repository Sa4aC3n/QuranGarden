package com.qurangarden.core.journey

import com.qurangarden.core.learning.PassageRecallEvidence
import com.qurangarden.core.learning.PassageRecallKind
import com.qurangarden.core.learning.PassageRecallTarget
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.quran.QuranVerse
import com.qurangarden.core.quran.SurahInfo
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class PassageJourneyRequirementsTest {
    private val child = ChildId.parse("12345678-abcd-4abc-8def-123456789abc")
    private val other = ChildId.parse("22345678-abcd-4abc-8def-123456789abc")
    private val generated = Instant.parse("2026-10-12T09:00:00Z")
    private val now = generated.plusSeconds(60)
    private val catalog = syntheticCatalog()
    private val continuous = PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 2, 3, 3)

    @Test fun linkRequirementsUseDirectedAdjacentReferencesIncludingFirstAyah() {
        assertEquals(listOf(
            PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1, 1, 2, 1),
            PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 2, 3, 3),
        ), PassageJourneyRequirements.targets(JourneyStepKind.LINK, listOf(AyahKey(1, 3), AyahKey(1, 1)), catalog))
    }

    @Test fun connectedRequirementsNeverJoinGapsOrSurahBoundaries() {
        val targets = PassageJourneyRequirements.targets(JourneyStepKind.CONNECTED_RECITATION,
            listOf(AyahKey(2, 2), AyahKey(1, 6), AyahKey(1, 2), AyahKey(1, 3)), catalog)
        assertEquals(listOf(continuous,
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 6, 7, 7),
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 2, 2, 3, 3)), targets)
    }

    @Test fun finalSingletonUsesPreviousAyahInsteadOfCrossingTheSurahBoundary() {
        assertEquals(listOf(PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 6, 7, 7)),
            PassageJourneyRequirements.targets(JourneyStepKind.CONNECTED_RECITATION, listOf(AyahKey(1, 7)), catalog))
    }

    @Test fun invalidDuplicatesUnavailableReferencesAndNonPassageStepsFailClosed() {
        assertThrows(IllegalArgumentException::class.java) {
            PassageJourneyRequirements.targets(JourneyStepKind.CONNECTED_RECITATION, listOf(AyahKey(1, 8)), catalog)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PassageJourneyRequirements.targets(JourneyStepKind.LINK, listOf(AyahKey(1, 2), AyahKey(1, 2)), catalog)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PassageJourneyRequirements.targets(JourneyStepKind.RECALL, listOf(AyahKey(1, 2)), catalog)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PassageJourneyRequirements.targets(JourneyStepKind.CONNECTED_RECITATION, listOf(AyahKey(3, 1)), catalog)
        }
    }

    @Test fun continuousProofCanCoverLargerRangeButDirectionCannotBeSubstituted() {
        val larger = evidence().copy(target = continuous.copy(startAyah = 1, endAyah = 5, anchorAyah = 5))
        assertTrue(PassageJourneyRequirements.isSatisfied(continuous, larger))
        val previous = PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 2, 3, 3)
        assertFalse(PassageJourneyRequirements.isSatisfied(previous, larger))
        assertFalse(PassageJourneyRequirements.isSatisfied(previous,
            evidence().copy(target = PassageRecallTarget(PassageRecallKind.CURRENT_TO_NEXT, 1, 2, 3, 2))))
        assertTrue(PassageJourneyRequirements.isSatisfied(previous, evidence().copy(target = previous)))
        assertFalse(PassageJourneyRequirements.isSatisfied(continuous,
            larger.copy(target = larger.target.copy(surah = 2))))
    }

    @Test fun onlyFreshSameChildUnassistedParentProofCanSatisfyARequirement() {
        val invalid = listOf(evidence().copy(childId = other), evidence().copy(occurredAt = generated.minusMillis(1)),
            evidence().copy(occurredAt = now.plusMillis(1)), evidence().copy(assisted = true),
            evidence().copy(parentConfirmed = false), evidence().copy(hiddenText = false),
            evidence().copy(continuous = false), evidence().copy(succeeded = false))
            .mapIndexed { index, proof -> proof.copy(eventId = "invalid-$index") }
        assertEquals(listOf(continuous), missing(listOf(continuous), invalid))
        assertEquals(emptyList<PassageRecallTarget>(), missing(listOf(continuous), invalid + evidence()))
        assertEquals(emptyList<PassageRecallTarget>(), missing(listOf(continuous),
            listOf(evidence().copy(occurredAt = generated), evidence().copy(eventId = "at-end", occurredAt = now))))
    }

    @Test fun incompleteCoverageRemainsMissingAndPartialProofsDoNotImplyCompletion() {
        val second = continuous.copy(startAyah = 5, endAyah = 6, anchorAyah = 6)
        assertEquals(listOf(second), missing(listOf(continuous, second), listOf(evidence())))
        assertEquals(listOf(evidence()), verified(listOf(continuous, second), listOf(evidence())))
    }

    @Test fun proofSelectionIsDeterministicAndOneCoveringEventIsNotDuplicated() {
        val older = evidence("old").copy(occurredAt = generated)
        val latestZ = evidence("z")
        val latestA = evidence("a")
        val input = listOf(latestZ, older, latestA, latestA)
        assertEquals(listOf(latestA), verified(listOf(continuous), input))
        assertEquals(listOf(latestA), verified(listOf(continuous), input.reversed()))
        val larger = latestA.copy(target = continuous.copy(startAyah = 1, endAyah = 7, anchorAyah = 7))
        assertEquals(listOf(larger), verified(listOf(continuous,
            continuous.copy(startAyah = 5, endAyah = 6, anchorAyah = 6)), listOf(larger)))
    }

    @Test fun conflictingEventIdentityAndInvalidTimeWindowFailClosed() {
        assertThrows(IllegalArgumentException::class.java) {
            verified(listOf(continuous), listOf(evidence(), evidence().copy(childId = other)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PassageJourneyRequirements.missingRequirements(listOf(continuous), listOf(evidence()), child, now, generated)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PassageJourneyRequirements.missingRequirements(listOf(continuous), listOf(evidence()), child,
                Instant.EPOCH.minusMillis(1), now)
        }
    }

    @Test fun structuralBackupCoverageRequiresActualPassageEvidenceAndNonemptyTargets() {
        assertTrue(PassageJourneyRequirements.hasVerifiedCoverage(JourneyStepKind.CONNECTED_RECITATION,
            listOf(AyahKey(1, 2), AyahKey(1, 3)), listOf(evidence()), child, generated, now))
        assertFalse(PassageJourneyRequirements.hasVerifiedCoverage(JourneyStepKind.CONNECTED_RECITATION,
            listOf(AyahKey(1, 2), AyahKey(1, 4)), listOf(evidence()), child, generated, now))
        assertFalse(PassageJourneyRequirements.hasVerifiedCoverage(JourneyStepKind.CONNECTED_RECITATION,
            emptyList(), listOf(evidence()), child, generated, now))
        assertFalse(PassageJourneyRequirements.hasVerifiedCoverage(JourneyStepKind.CONNECTED_RECITATION,
            listOf(AyahKey(1, 2)), emptyList(), child, generated, now))
        assertFalse(PassageJourneyRequirements.hasVerifiedCoverage(JourneyStepKind.LINK,
            listOf(AyahKey(1, 3)), listOf(evidence()), child, generated, now))
        val previous = PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 2, 3, 3)
        assertTrue(PassageJourneyRequirements.hasVerifiedCoverage(JourneyStepKind.LINK,
            listOf(AyahKey(1, 3)), listOf(evidence().copy(target = previous)), child, generated, now))
    }

    private fun missing(targets: List<PassageRecallTarget>, proofs: List<PassageRecallEvidence>) =
        PassageJourneyRequirements.missingRequirements(targets, proofs, child, generated, now)
    private fun verified(targets: List<PassageRecallTarget>, proofs: List<PassageRecallEvidence>) =
        PassageJourneyRequirements.verifiedEvidence(targets, proofs, child, generated, now)
    private fun evidence(eventId: String = "passage") = PassageRecallEvidence(eventId,
        child, continuous, hiddenText = true, continuous = true, assisted = false,
        succeeded = true, parentConfirmed = true, occurredAt = now)

    private fun syntheticCatalog(): QuranCatalog {
        // Secular fixture, not scripture. The singleton surah probes fail-closed source bounds.
        val surahs = (1..114).map { SurahInfo(it, "Synthetic station $it", "Synthetic station $it",
            if (it == 1) 7 else if (it == 3) 1 else 3) }
        val verses = surahs.flatMap { surah -> (1..surah.ayahCount).map {
            QuranVerse(AyahKey(surah.number, it), "Synthetic path ${surah.number}/$it")
        } }
        return QuranCatalog(surahs, verses)
    }
}
