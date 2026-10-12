package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.journey.JourneyRepository
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.app.sync.RoomFamilySyncStore
import com.qurangarden.core.journey.CompanionMode
import com.qurangarden.core.journey.CompanionSession
import com.qurangarden.core.journey.CompanionState
import com.qurangarden.core.journey.HabitAnchor
import com.qurangarden.core.journey.HabitAnchorType
import com.qurangarden.core.journey.JourneyType
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ProgressKey
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Real generated Room @Upsert, FK relationships and sync triggers on native SQLite. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChildProfileEditTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var repository: QuranGardenRepository
    private val at = Instant.parse("2026-10-09T09:00:00Z")
    private val zone = ZoneId.of("Africa/Cairo")

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        repository = QuranGardenRepository(database)
    }

    @After fun teardown() { repository.close(); database.close() }

    @Test fun aliasAndAgeEditPreservesIdentityEveryOwnedLearningRelationAndOtherChild() = runBlocking {
        val child = repository.createChild("Old alias", AgeBand.AGES_4_TO_6, 4)
        val other = repository.createChild("Other", AgeBand.AGES_10_TO_12, 6)
        val journeys = JourneyRepository(database, Clock.fixed(at, zone), zone)
        repository.recordRecall(evidence(child.id, "first"))
        repository.recordRecall(evidence(child.id, "second"))
        repository.recordRecall(evidence(child.id, "stable", at.plusSeconds(86_400)))
        repository.recordRecall(evidence(other.id, "other-attempt"))
        val session = session(child.id)
        repository.saveSession(child.id, session)
        val journey = journeys.today(child.id, JourneyType.MORNING, listOf(AyahKey(1, 1)))
        val anchor = HabitAnchor(UUID.randomUUID(), ChildId.parse(child.id), HabitAnchorType.AFTER_BREAKFAST,
            "بعد الفطور", "After breakfast", LocalTime.of(8, 0), true, JourneyType.MORNING)
        val companion = CompanionState(CompanionSession(ChildId.parse(child.id), CompanionMode.BEDTIME,
            listOf(AyahKey(1, 1), AyahKey(1, 2)), 3), 1, 2)
        journeys.saveAnchor(child.id, anchor)
        journeys.saveCompanion(child.id, companion)
        val beforeProgress = repository.getProgress(child.id)
        val beforeAttempts = attemptRows(child.id)
        val beforeUnlocks = repository.unlocks(child.id)
        assertTrue(beforeUnlocks.isNotEmpty())
        val otherProgress = repository.getProgress(other.id)
        val otherRevision = revisionRows(other.id)
        val sequence = database.syncDao().identity().sequence
        val priorEntity = checkNotNull(database.dao().getChild(child.id))

        var guardCalls = 0
        val edited = repository.updateChildProfile(child.id, "  New alias  ", AgeBand.AGES_7_TO_9) { guardCalls++ }

        assertEquals(2, guardCalls)
        assertEquals(child.copy(name = "New alias", ageBand = AgeBand.AGES_7_TO_9), edited)
        assertEquals(edited, repository.getChild(child.id))
        assertEquals(edited, repository.children.value.first { it.id == child.id })
        val updatedEntity = checkNotNull(database.dao().getChild(child.id))
        assertEquals(child.createdAtMillis, updatedEntity.createdAtMillis)
        assertEquals(child.dailyAyahs, updatedEntity.dailyAyahs)
        assertTrue(updatedEntity.updatedAtMillis > priorEntity.updatedAtMillis)
        assertEquals(beforeProgress, repository.getProgress(child.id))
        assertEquals(beforeAttempts, attemptRows(child.id))
        assertEquals(session, repository.getSession(child.id))
        assertEquals(beforeUnlocks, repository.unlocks(child.id))
        assertEquals(journey, journeys.get(journey.key))
        assertEquals(listOf(anchor), journeys.anchors(child.id))
        assertEquals(companion, journeys.companion(child.id))
        assertEquals(other, repository.getChild(other.id))
        assertEquals(otherProgress, repository.getProgress(other.id))
        assertEquals(otherRevision, revisionRows(other.id))
        assertEquals(sequence + 1, database.syncDao().identity().sequence)
        val childRevision = database.syncDao().revisions().single { it.kind == "CHILD" && it.childId == child.id }
        assertEquals(sequence + 1, childRevision.counter)
        assertEquals(updatedEntity.updatedAtMillis, childRevision.updatedAtMillis)
        assertFalse(childRevision.deleted)
    }

    @Test fun editAdvancesFutureRestoredTimestampAndPreservesCreationAndQuantity() = runBlocking {
        val child = repository.createChild("Restored", AgeBand.AGES_7_TO_9, 7)
        val future = System.currentTimeMillis() + 86_400_000L
        val entity = checkNotNull(database.dao().getChild(child.id)).also { it.updatedAtMillis = future }
        database.dao().upsertChild(entity)
        repository.updateChildProfile(child.id, "Restored edit", AgeBand.AGES_13_AND_UP)
        val updated = checkNotNull(database.dao().getChild(child.id))
        assertEquals(future + 1L, updated.updatedAtMillis)
        assertEquals(child.createdAtMillis, updated.createdAtMillis)
        assertEquals(7, updated.dailyAyahs)
        assertEquals(updated.updatedAtMillis,
            database.syncDao().revisions().single { it.kind == "CHILD" }.updatedAtMillis)
    }

    @Test fun blankOverlongMalformedAndMissingProfilesDoNotChangeAnyExistingChildOrRevision() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        val before = revisionRows(child.id)
        val sequence = database.syncDao().identity().sequence
        rejects { repository.updateChildProfile(child.id, "  ", AgeBand.AGES_4_TO_6) }
        rejects { repository.updateChildProfile(child.id, "x".repeat(41), AgeBand.AGES_4_TO_6) }
        rejects { repository.updateChildProfile("not-a-uuid", "Alias", AgeBand.AGES_4_TO_6) }
        rejects { repository.updateChildProfile(UUID.randomUUID().toString(), "Alias", AgeBand.AGES_4_TO_6) }
        assertEquals(child, repository.getChild(child.id))
        assertEquals(before, revisionRows(child.id))
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertEquals(listOf(child), repository.children.value)
    }

    @Test fun fortyCharacterTrimmedAliasAndEachSupportedAgeBandAreAccepted() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        AgeBand.entries.forEach { band ->
            val edited = repository.updateChildProfile(child.id, "  ${"ن".repeat(40)}  ", band)
            assertEquals("ن".repeat(40), edited.name)
            assertEquals(band, edited.ageBand)
            assertEquals(child.id, edited.id)
        }
    }

    @Test fun internalIsoControlCharactersCannotChangeProfileOrSyncMetadata() = runBlocking {
        val child = repository.createChild("نور", AgeBand.AGES_7_TO_9)
        repository.recordRecall(evidence(child.id, "preserved-alias-recall"))
        repository.saveSession(child.id, session(child.id))
        val updatedAt = checkNotNull(database.dao().getChild(child.id)).updatedAtMillis
        val revisions = revisionRows(child.id)
        val sequence = database.syncDao().identity().sequence
        val progress = repository.getProgress(child.id)
        val attempts = attemptRows(child.id)

        ((0..0x1f) + (0x7f..0x9f)).forEach { code ->
            rejectsInvalidAlias { repository.updateChildProfile(child.id, "نو${code.toChar()}ر", AgeBand.AGES_4_TO_6) }
        }

        assertEquals(child, repository.getChild(child.id))
        assertEquals(updatedAt, checkNotNull(database.dao().getChild(child.id)).updatedAtMillis)
        assertEquals(listOf(child), repository.children.value)
        assertEquals(revisions, revisionRows(child.id))
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertEquals(progress, repository.getProgress(child.id))
        assertEquals(attempts, attemptRows(child.id))
        assertEquals(session(child.id), repository.getSession(child.id))
    }

    @Test fun internalIsoControlCharactersCannotCreateProfilesOrSyncRevisions() = runBlocking {
        val child = repository.createChild("Existing", AgeBand.AGES_7_TO_9)
        val updatedAt = checkNotNull(database.dao().getChild(child.id)).updatedAtMillis
        val revisions = revisionRows(child.id)
        val sequence = database.syncDao().identity().sequence

        ((0..0x1f) + (0x7f..0x9f)).forEach { code ->
            rejectsInvalidAlias { repository.createChild("اسم${code.toChar()}طفل", AgeBand.AGES_4_TO_6) }
        }

        assertEquals(listOf(child), repository.listChildren())
        assertEquals(listOf(child), repository.children.value)
        assertEquals(updatedAt, checkNotNull(database.dao().getChild(child.id)).updatedAtMillis)
        assertEquals(revisions, revisionRows(child.id))
        assertEquals(sequence, database.syncDao().identity().sequence)
    }

    @Test fun ordinaryArabicAliasesKeepInnerSpacesAndDiacriticsAndExportAfterCreateAndEdit() = runBlocking {
        val createdAlias = "نُور عبد الرحمن"
        val editedAlias = "آمنة بِنْتُ أحمد"
        val catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        val store = RoomFamilySyncStore(database, catalog) { true }

        val child = repository.createChild("  $createdAlias  ", AgeBand.AGES_7_TO_9, 4)
        assertEquals(createdAlias, child.name)
        assertEquals(createdAlias, store.snapshot().children.single().name)

        val edited = repository.updateChildProfile(child.id, "  $editedAlias  ", AgeBand.AGES_10_TO_12)
        assertEquals(child.copy(name = editedAlias, ageBand = AgeBand.AGES_10_TO_12), edited)
        val snapshot = store.snapshot()
        assertEquals(child.id, snapshot.children.single().id)
        assertEquals(editedAlias, snapshot.children.single().name)
        assertEquals(edited, repository.getChild(child.id))
    }

    @Test fun revokedGrantAtTransactionEntryCannotEditFieldsOrSyncMetadata() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        val before = revisionRows(child.id)
        val sequence = database.syncDao().identity().sequence
        var calls = 0
        rejects {
            repository.updateChildProfile(child.id, "Denied", AgeBand.AGES_4_TO_6) {
                calls++
                throw ParentOperationRejectedException()
            }
        }
        assertEquals(1, calls)
        assertEquals(child, repository.getChild(child.id))
        assertEquals(listOf(child), repository.children.value)
        assertEquals(before, revisionRows(child.id))
        assertEquals(sequence, database.syncDao().identity().sequence)
    }

    @Test fun grantRevokedBeforeCommitRollsBackEditAndItsRevisionPreservingLearning() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        repository.recordRecall(evidence(child.id, "preserved-recall"))
        repository.saveSession(child.id, session(child.id))
        val before = revisionRows(child.id)
        val sequence = database.syncDao().identity().sequence
        val progress = repository.getProgress(child.id)
        val attempts = attemptRows(child.id)
        var calls = 0
        rejects {
            repository.updateChildProfile(child.id, "Rolled back", AgeBand.AGES_4_TO_6) {
                if (++calls == 2) throw ParentOperationRejectedException()
            }
        }
        assertEquals(2, calls)
        assertEquals(child, repository.getChild(child.id))
        assertEquals(listOf(child), repository.children.value)
        assertEquals(before, revisionRows(child.id))
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertEquals(progress, repository.getProgress(child.id))
        assertEquals(attempts, attemptRows(child.id))
        assertEquals(session(child.id), repository.getSession(child.id))
    }

    @Test fun unchangedMetadataChecksAuthorityWithoutCreatingANewRevision() = runBlocking {
        val child = repository.createChild("Original", AgeBand.AGES_7_TO_9)
        val timestamp = checkNotNull(database.dao().getChild(child.id)).updatedAtMillis
        val revisions = revisionRows(child.id)
        val sequence = database.syncDao().identity().sequence
        var calls = 0
        assertEquals(child, repository.updateChildProfile(child.id, " Original ", child.ageBand) { calls++ })
        assertEquals(2, calls)
        assertEquals(timestamp, checkNotNull(database.dao().getChild(child.id)).updatedAtMillis)
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertEquals(revisions, revisionRows(child.id))
    }

    @Test fun editingDeletedChildCannotRecreateItsUuidOrClearItsTombstone() = runBlocking {
        val child = repository.createChild("Deleted", AgeBand.AGES_7_TO_9)
        repository.deleteChild(child.id)
        val before = revisionRows(child.id)
        val sequence = database.syncDao().identity().sequence
        rejects { repository.updateChildProfile(child.id, "Recreated", AgeBand.AGES_4_TO_6) }
        assertNull(repository.getChild(child.id))
        assertTrue(repository.listChildren().isEmpty())
        assertEquals(before, revisionRows(child.id))
        assertEquals(sequence, database.syncDao().identity().sequence)
        assertTrue(database.syncDao().revisions().single { it.kind == "CHILD" }.deleted)
    }

    @Test fun editedProfileAndUnchangedSessionSurviveDatabaseReopen() = runBlocking {
        val name = "profile-edit-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, QuranGardenDatabase::class.java, name)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        var durable = open()
        var repo = QuranGardenRepository(durable)
        try {
            val child = repo.createChild("Original", AgeBand.AGES_7_TO_9, 5)
            repo.saveSession(child.id, session(child.id))
            val edited = repo.updateChildProfile(child.id, "Saved alias", AgeBand.AGES_10_TO_12)
            val updateAt = checkNotNull(durable.dao().getChild(child.id)).updatedAtMillis
            repo.close(); durable.close()
            durable = open(); repo = QuranGardenRepository(durable)
            assertEquals(edited, repo.listChildren().single())
            assertEquals(session(child.id), repo.getSession(child.id))
            assertEquals(updateAt, checkNotNull(durable.dao().getChild(child.id)).updatedAtMillis)
            assertEquals(updateAt, durable.syncDao().revisions().single { it.kind == "CHILD" }.updatedAtMillis)
        } finally { repo.close(); durable.close(); context.deleteDatabase(name) }
    }

    private fun evidence(childId: String, event: String, occurredAt: Instant = at) = RecallEvidence(event,
        ProgressKey(ChildId.parse(childId), AyahKey(1, 1)), true, true, true, occurredAt)

    private fun session(childId: String) = SessionRecord(childId, 1, 1, 1, "REPEAT", repeatIndex = 2,
        startedAtMillis = at.toEpochMilli())

    private fun attemptRows(childId: String) = database.dao().listAttempts(childId).map { row ->
        listOf(row.eventId, row.childId, row.surah, row.ayah, row.recalledWithoutText, row.connectedRecall,
            row.parentConfirmed, row.occurredAtMillis)
    }

    private fun revisionRows(childId: String) = database.syncDao().revisions().filter { it.childId == childId }.map { row ->
        listOf(row.kind, row.childId, row.recordKey, row.counter, row.deviceId, row.updatedAtMillis, row.deleted)
    }

    private suspend fun rejects(block: suspend () -> Unit) {
        try { block(); fail("Expected edit to be refused.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }

    private suspend fun rejectsInvalidAlias(block: suspend () -> Unit) {
        try { block(); fail("Expected the alias containing an ISO control character to be refused.") }
        catch (_: IllegalArgumentException) { }
    }
}
