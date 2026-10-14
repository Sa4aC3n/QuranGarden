package com.qurangarden.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.sync.RoomFamilySyncStore
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.audio.ChildAudioReaderSelection
import com.qurangarden.core.model.*
import com.qurangarden.core.quran.*
import com.qurangarden.core.sync.*
import java.time.Instant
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChildAudioReaderRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: QuranGardenDatabase
    private lateinit var family: QuranGardenRepository
    private lateinit var readers: ChildAudioReaderRepository
    private val at = Instant.parse("2030-01-01T09:00:00Z")
    private lateinit var catalog: QuranCatalog
    @Before fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = newDatabase(); bind()
        catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
    }
    @After fun close() { database.close() }
    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
        .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
    private fun bind() { family = QuranGardenRepository(database); readers = ChildAudioReaderRepository(database) }
    private suspend fun child(name: String = "Fixture alpha") = family.createChild(name, AgeBand.AGES_7_TO_9)
    private suspend fun rejects(block: suspend () -> Unit) {
        try { block(); fail("Revoked, invalid or foreign reader access must fail.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }

    @Test fun unconfiguredChildHasNoManufacturedReaderChoiceOrConsentRow() = runBlocking {
        val child = child()
        assertNull(readers.selection(child.id)); assertNull(family.getChildConfiguration(child.id)!!.audioReaderSelection)
        assertNull(database.childAudioReaderDao().selection(child.id))
        assertEquals(AudioReader.MISHARY, AudioReader.DEFAULT)
    }

    @Test fun explicitParentChoiceIsIsolatedAndActualConfigurationReturnsIt() = runBlocking {
        val a = child(); val b = child("Fixture beta")
        val saved = readers.save(a.id, AudioReader.SUDAIS, at) {}
        assertEquals(ChildId.parse(a.id), saved.childId); assertEquals(AudioReader.SUDAIS, saved.reader)
        assertEquals(saved, family.getChildConfiguration(a.id)!!.audioReaderSelection)
        assertNull(readers.selection(b.id)); assertNull(family.getChildConfiguration(b.id)!!.audioReaderSelection)
        val revision = database.syncDao().revisions().single { it.kind == "CHILD_AUDIO_READER" }
        assertEquals(a.id, revision.childId); assertEquals(a.id, revision.recordKey)
        assertEquals(saved.updatedAt.toEpochMilli(), revision.updatedAtMillis)
    }

    @Test fun unrelatedLanguageAvatarAndLegacyProfileSavesNeverResetActualReaderChoice() = runBlocking {
        val child = child(); val saved = readers.save(child.id, AudioReader.SUDAIS, at) {}
        family.saveChildProfileAndPlan(child.id, child.name, child.ageBand, 4,
            ChildSettings(ChildId.parse(child.id), AppLanguage.ENGLISH, "flower", at), null, null) {}
        assertEquals(saved, readers.selection(child.id))
        family.saveChildProfileAndPlan(child.id, "Renamed fixture", child.ageBand, 5, null, null, null) {}
        assertEquals(saved, readers.selection(child.id)); assertNull(family.getChildConfiguration(child.id)!!.settings)
    }

    @Test fun parentGrantRevocationAfterWriteRollsBackChoiceAndEveryRevision() = runBlocking {
        val child = child(); val sequence = database.syncDao().identity().sequence; var checks = 0
        rejects { readers.save(child.id, AudioReader.SUDAIS, at) { check(++checks == 1) } }
        assertNull(readers.selection(child.id)); assertEquals(sequence, database.syncDao().identity().sequence)
        assertTrue(database.syncDao().revisions().none { it.kind == "CHILD_AUDIO_READER" })
        assertEquals(2, checks)
    }

    @Test fun repeatingSameChoiceIsIdempotentAndDoesNotManufactureANewTimestamp() = runBlocking {
        val child = child(); val first = readers.save(child.id, AudioReader.SUDAIS, at) {}
        val sequence = database.syncDao().identity().sequence
        val repeated = readers.save(child.id, AudioReader.SUDAIS, at.plusSeconds(100)) {}
        assertEquals(first, repeated); assertEquals(sequence, database.syncDao().identity().sequence)
    }

    @Test fun newExplicitChoiceAdvancesBeyondFutureImportedRowAndDeletionRevision() = runBlocking {
        val child = child(); val future = at.plusSeconds(1000).toEpochMilli()
        database.childAudioReaderDao().upsert(ChildAudioReaderEntity().also {
            it.childId = child.id; it.readerRef = AudioReader.SUDAIS.stableRef; it.updatedAtMillis = future
        })
        val original = readers.save(child.id, AudioReader.MISHARY, at) {}
        assertEquals(future + 1, original.updatedAt.toEpochMilli())
        database.openHelper.writableDatabase.execSQL("DELETE FROM child_audio_readers WHERE childId=?", arrayOf(child.id))
        val tombstone = database.childAudioReaderDao().revisionTimestamp(child.id)!!
        val renewed = readers.save(child.id, AudioReader.SUDAIS, at) {}
        assertTrue(renewed.updatedAt.toEpochMilli() > tombstone)
        assertEquals(AudioReader.SUDAIS, renewed.reader)
    }

    @Test fun parentCanExplicitlySelectOriginalReaderWithoutDeletingIndependentSettings() = runBlocking {
        val child = child(); readers.save(child.id, AudioReader.SUDAIS, at) {}
        family.saveChildProfileAndPlan(child.id, child.name, child.ageBand, 3,
            ChildSettings(ChildId.parse(child.id), AppLanguage.ARABIC, "leaf", at), null, null) {}
        val saved = readers.save(child.id, AudioReader.MISHARY, at.plusMillis(1)) {}
        assertEquals(AudioReader.MISHARY, saved.reader)
        assertNotNull(family.getChildConfiguration(child.id)!!.settings)
        assertNotNull(database.childAudioReaderDao().selection(child.id))
    }

    @Test fun childDeletionCascadesOnlyTheirReaderAndRetainsPermanentReaderTombstone() = runBlocking {
        val a = child(); val b = child("Fixture beta")
        readers.save(a.id, AudioReader.SUDAIS, at) {}; readers.save(b.id, AudioReader.SUDAIS, at) {}
        family.deleteChild(a.id)
        assertNull(database.childAudioReaderDao().selection(a.id)); assertEquals(AudioReader.SUDAIS, readers.selection(b.id)!!.reader)
        assertTrue(database.syncDao().revisions().single { it.kind == "CHILD_AUDIO_READER" && it.childId == a.id }.deleted)
        rejects { readers.save(a.id, AudioReader.MISHARY, at.plusSeconds(1)) {} }
    }

    @Test fun malformedStoredReaderCannotSilentlyFallbackOrBeOverwrittenAsValidConsent() = runBlocking {
        val child = child()
        database.childAudioReaderDao().upsert(ChildAudioReaderEntity().also {
            it.childId = child.id; it.readerRef = "https://arbitrary.example/audio"; it.updatedAtMillis = at.toEpochMilli()
        })
        rejects { readers.selection(child.id) }
        rejects { family.getChildConfiguration(child.id) }
        rejects { readers.save(child.id, AudioReader.MISHARY, at.plusSeconds(1)) {} }
        assertEquals("https://arbitrary.example/audio", database.childAudioReaderDao().selection(child.id)!!.readerRef)
    }

    @Test fun configurationCannotAttachAnotherChildsIndependentReaderSelection() = runBlocking {
        val a = child(); val b = child("Fixture beta")
        assertThrows(IllegalArgumentException::class.java) {
            ChildConfiguration(a, null, null, ChildAudioReaderSelection(ChildId.parse(b.id), AudioReader.SUDAIS, at))
        }
        Unit
    }

    @Test fun sourceLevelTwoDatabaseSyncAndOldSettingsRestorePreserveActualNewReader() = runBlocking {
        val child = child(); readers.save(child.id, AudioReader.SUDAIS, at) {}
        val sourceStore = RoomFamilySyncStore(database, catalog) { true }; val original = sourceStore.snapshot()
        val passphrase = "synthetic reader backup fixture".toCharArray()
        val encrypted = EncryptedFamilyBackup.encrypt(original, passphrase)
        val portable = try { EncryptedFamilyBackup.decrypt(encrypted, passphrase) }
            finally { passphrase.fill('\u0000'); encrypted.fill(0) }
        assertEquals(original, portable)
        val other = newDatabase()
        try {
            val targetStore = RoomFamilySyncStore(other, catalog) { true }
            targetStore.restore(portable, approvedForeignImport = true, adoptForeignFamily = true)
            assertEquals(AudioReader.SUDAIS, ChildAudioReaderRepository(other).selection(child.id)!!.reader)
            val old = original.copy(schemaVersion = 5, audioReaders = emptyList(), sequence = original.sequence + 10,
                childSettings = listOf(BackupChildSettings(child.id, "en", "flower",
                    SyncStamp(original.sequence + 5, original.deviceId, at.plusSeconds(100).toEpochMilli()))))
            targetStore.restore(old)
            val restored = targetStore.snapshot()
            assertEquals(AudioReader.SUDAIS.stableRef, restored.audioReaders.single().readerRef)
            assertEquals("en", restored.childSettings.single().uiLanguageTag)
            assertEquals(original.audioReaders, restored.audioReaders)
        } finally { other.close() }
    }

    @Test fun restoringAfterParentAccessExpiresRollsBackReaderChoiceAndWholeFamilyIdentity() = runBlocking {
        val child = child(); readers.save(child.id, AudioReader.SUDAIS, at) {}
        val original = RoomFamilySyncStore(database, catalog) { true }.snapshot()
        val incoming = original.copy(sequence = original.sequence + 10, audioReaders = original.audioReaders.map {
            it.copy(readerRef = AudioReader.MISHARY.stableRef,
                stamp = SyncStamp(original.sequence + 5, original.deviceId, at.plusSeconds(100).toEpochMilli()))
        })
        var checks = 0
        rejects { RoomFamilySyncStore(database, catalog) { ++checks <= 3 }.restore(incoming) }
        assertEquals(original, RoomFamilySyncStore(database, catalog) { true }.snapshot().copy(createdAtMillis = original.createdAtMillis))
        assertEquals(AudioReader.SUDAIS, readers.selection(child.id)!!.reader)
    }
}
