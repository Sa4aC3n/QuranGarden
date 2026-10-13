package com.qurangarden.core.sync

import com.qurangarden.core.learning.*
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.*
import org.junit.Assert.*
import org.junit.Test

/** Secular references prove portable exact-range evidence without generating religious content. */
class SnapshotV4PassageCareTest {
    private val family = "00000000-0000-4000-8000-000000000001"
    private val device = "00000000-0000-4000-8000-000000000002"
    private val child = "00000000-0000-4000-8000-000000000003"
    private fun stamp(time: Long = 100) = SyncStamp(2, device, time)
    private val target = PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 1, 3, 3)
    private fun catalog(count: Int = 7) = QuranCatalog(listOf(SurahInfo(1, "Fixture range", "Fixture range", count)),
        (1..count).map { QuranVerse(AyahKey(1, it), "Secular station $it") })
    private fun passage(value: PassageRecallTarget = target) = BackupPassageAttempt("range-proof", child,
        value.kind.name, value.surah, value.startAyah, value.endAyah, value.anchorAyah,
        true, true, false, true, true, 100, stamp())
    private fun snapshot(value: PassageRecallTarget = target) = FamilySnapshot(schemaVersion = 4, familyId = family, deviceId = device,
        sequence = 10, createdAtMillis = 100,
        children = listOf(BackupChild(child, "Fixture child", "AGES_7_TO_9", 10, 3, stamp())),
        progress = emptyList(), attempts = emptyList(), sessions = emptyList(), unlocks = emptyList(),
        passageAttempts = listOf(passage(value)),
        journeys = listOf(BackupJourney(child, "1970-01-01", "MORNING", "UTC", 50, false, 2, 1, 100, stamp())),
        journeyItems = listOf(BackupJourneyItem(child, "1970-01-01", "MORNING", 0,
            if (value.kind == PassageRecallKind.CONTINUOUS) "CONNECTED_RECITATION" else "LINK",
            value.ayahs, "COMPLETED", null, null, 100, listOf("range-proof"), stamp(), listOf(value))))
    private fun refuses(block: () -> Any?) = assertThrows(IllegalArgumentException::class.java) { block() }

    @Test fun generationTwoExactRangeStartCareRoundTripsWithoutIndividualAyahCredit() {
        val value = snapshot().validateCanonicalAyahs(catalog())
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        assertEquals(listOf(target), value.journeyItems.single().passageRecallTargets)
        assertTrue(value.progress.isEmpty()); assertTrue(value.attempts.isEmpty()); assertTrue(value.rewardGrants.isEmpty())
        assertEquals(value, FamilySnapshotMerger.merge(value, value))
    }

    @Test fun exactCareCannotSubstituteAdjacentOrContinuousProofForStoredRangeStartDirection() {
        val value = snapshot()
        listOf(PassageRecallTarget(PassageRecallKind.PREVIOUS_TO_CURRENT, 1, 2, 3, 3),
            PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 3, 3),
            PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 2, 3, 3)).forEach { other ->
            refuses { value.copy(passageAttempts = listOf(passage(other))).validateCanonicalAyahs(catalog()) }
        }
    }

    @Test fun fullRangeMetadataRejectsPartialReorderedDuplicateAndWrongStepTargets() {
        val value = snapshot(); val item = value.journeyItems.single()
        listOf(item.copy(targetAyahs = listOf(AyahKey(1, 3))), item.copy(targetAyahs = target.ayahs.reversed()),
            item.copy(passageRecallTargets = listOf(target, target)), item.copy(kind = "CONNECTED_RECITATION"),
            item.copy(kind = "RECALL")).forEach { other ->
            refuses { value.copy(journeyItems = listOf(other)).validate() }
        }
    }

    @Test fun pendingExactMetadataAlsoNeedsCanonicalReferencesBeforeAtomicImport() {
        val invalid = PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 1, 8, 8)
        val value = snapshot(invalid).copy(passageAttempts = emptyList(), journeys = snapshot(invalid).journeys.map {
            it.copy(completedAtMillis = null) }, journeyItems = snapshot(invalid).journeyItems.map {
            it.copy(status = "PENDING", completedAtMillis = null, evidenceEventIds = emptyList()) })
        value.validate()
        refuses { value.validateCanonicalAyahs(catalog()) }
    }

    @Test fun everyOldSchemaAndHistoricalGenerationOneRejectsNewCareClassification() {
        val value = snapshot()
        listOf(1, 2, 3).forEach { version -> refuses { value.copy(schemaVersion = version).validate() } }
        refuses { value.copy(journeys = value.journeys.map { it.copy(generationAlgorithmVersion = 1) }).validate() }
    }

    @Test fun generationTwoNormalConnectedFallbackKeepsTypedProofWithCanonicalRequirements() {
        val continuous = PassageRecallTarget(PassageRecallKind.CONTINUOUS, 1, 1, 3, 3)
        val value = snapshot(continuous).copy(journeyItems = snapshot(continuous).journeyItems.map {
            it.copy(targetAyahs = listOf(AyahKey(1, 1), AyahKey(1, 2)), passageRecallTargets = emptyList()) })
        value.validateCanonicalAyahs(catalog())
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
    }

    @Test fun generationTwoPassageCannotUseLegacySingleAyahBooleanEvidenceWhileHistoryRemainsPortable() {
        val value = snapshot().copy(passageAttempts = emptyList(),
            attempts = listOf(BackupAttempt("single-one", child, 1, 1, true, true, true, 100, stamp()),
                BackupAttempt("single-two", child, 1, 2, true, true, true, 100, stamp())),
            journeyItems = snapshot().journeyItems.map { it.copy(kind = "CONNECTED_RECITATION",
                targetAyahs = listOf(AyahKey(1, 1), AyahKey(1, 2)), evidenceEventIds = listOf("single-one", "single-two"),
                passageRecallTargets = emptyList()) })
        refuses { value.validate() }
        val historical = value.copy(schemaVersion = 3,
            journeys = value.journeys.map { it.copy(generationAlgorithmVersion = 1) })
        historical.validateCanonicalAyahs(catalog())
        assertEquals(historical, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(historical)))
    }

    @Test fun versionFourFullCanonicalCareRangeCanExceedHistoricalTwentyAyahTransportLimit() {
        val larger = PassageRecallTarget(PassageRecallKind.RANGE_START_TO_CURRENT, 1, 1, 31, 31)
        val value = snapshot(larger).validateCanonicalAyahs(catalog(31))
        assertEquals(value, FamilySnapshotCodec.decode(FamilySnapshotCodec.encode(value)))
        val oldPending = value.copy(schemaVersion = 3, passageAttempts = emptyList(),
            journeys = value.journeys.map { it.copy(generationAlgorithmVersion = 1, completedAtMillis = null) },
            journeyItems = value.journeyItems.map { it.copy(status = "PENDING", completedAtMillis = null,
                evidenceEventIds = emptyList(), passageRecallTargets = emptyList()) })
        refuses { oldPending.validate() }
        val tooMany = value.copy(passageAttempts = emptyList(), journeys = value.journeys.map {
            it.copy(completedAtMillis = null) }, journeyItems = value.journeyItems.map { it.copy(
            targetAyahs = (1..1001).map { ayah -> AyahKey(1, ayah) }, status = "PENDING",
            completedAtMillis = null, evidenceEventIds = emptyList(), passageRecallTargets = emptyList()) })
        refuses { tooMany.validate() }
    }
}
