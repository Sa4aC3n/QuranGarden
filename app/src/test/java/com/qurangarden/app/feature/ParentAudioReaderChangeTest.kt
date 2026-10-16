package com.qurangarden.app.feature

import android.content.Context
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDiskIOException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qurangarden.app.data.ChildAudioReaderRepository
import com.qurangarden.app.data.ParentOperationRejectedException
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.data.QuranGardenRepository
import com.qurangarden.app.data.SessionRecord
import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.audio.AudioReader
import com.qurangarden.core.learning.MemorizationPlan
import com.qurangarden.core.learning.RecallEvidence
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.ChildId
import com.qurangarden.core.model.ChildSettings
import com.qurangarden.core.model.ProgressKey
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** Actual Room writes followed by a failing optional source, matching the phone's action order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ParentAudioReaderChangeTest {
    private lateinit var database: QuranGardenDatabase
    private lateinit var family: QuranGardenRepository
    private lateinit var readers: ChildAudioReaderRepository
    private lateinit var state: AppState
    private lateinit var request: ParentAudioReaderRequest
    private val at = Instant.parse("2030-01-01T09:00:00Z")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, QuranGardenDatabase::class.java)
            .addCallback(QuranGardenDatabase.CALLBACK).allowMainThreadQueries().build()
        family = QuranGardenRepository(database)
        readers = ChildAudioReaderRepository(database)
        val child = family.createChild("Reader fixture", AgeBand.AGES_7_TO_9)
        val owner = ChildId.parse(child.id)
        val catalog = (AndroidQuranProvider(context.assets).load() as QuranLoadResult.Available).catalog
        val configuration = family.saveChildProfileAndPlan(child.id, child.name, child.ageBand, 3,
            ChildSettings(owner, AppLanguage.ENGLISH, "flower", at),
            MemorizationPlan(owner, 114, 1, 6, 127, 127, 2, at), catalog) {}
        family.recordRecall(RecallEvidence("reader-fixture-recall", ProgressKey(owner, AyahKey(114, 1)),
            true, true, true, at))
        family.saveSession(child.id, SessionRecord(child.id, 114, 2, 2, "RECALL", startedAtMillis = at.toEpochMilli()))
        state = AppState(loading = false, pinReady = true, parentOpen = true, securityEpoch = 7,
            profiles = family.listChildren(), selectedChildId = child.id, childConfiguration = configuration,
            progress = family.getProgress(child.id), session = family.getSession(child.id),
            gardenUnlocks = family.unlocks(child.id))
        request = ParentAudioReaderRequest(owner, 7, AudioReader.SUDAIS)
    }

    @After fun close() { database.close() }

    @Test fun sourceFailureAfterReaderCommitPreservesFamilyAndAllowsSwitchingBack() = runBlocking {
        val before = state
        val prepared = commitParentAudioReaderChange(request, readers, at.plusSeconds(1), {},
            { state = state.withSavedAudioReader(request, it) }, { throw IOException("Synthetic source failure") })
        assertFalse(prepared)
        val saved = checkNotNull(readers.selection(request.childId.toString()))
        assertEquals(AudioReader.SUDAIS, saved.reader)
        assertEquals(before.copy(childConfiguration = before.childConfiguration!!.copy(audioReaderSelection = saved)), state)
        assertEquals(before.progress, family.getProgress(request.childId.toString()))
        assertEquals(before.session, family.getSession(request.childId.toString()))
        assertEquals(before.childConfiguration!!.settings, family.getChildConfiguration(request.childId.toString())!!.settings)
        assertEquals(before.childConfiguration!!.plan, family.getChildConfiguration(request.childId.toString())!!.plan)
        assertEquals(before.profiles, family.listChildren())
        assertFalse(state.fatalStorageError)

        val back = request.copy(reader = AudioReader.MISHARY)
        assertTrue(commitParentAudioReaderChange(back, readers, at.plusSeconds(2), {},
            { state = state.withSavedAudioReader(back, it) }, {}))
        assertEquals(AudioReader.MISHARY, readers.selection(request.childId.toString())!!.reader)
        assertEquals(AudioReader.MISHARY, state.selectedConfiguration!!.audioReaderSelection!!.reader)
        assertEquals(before.progress, family.getProgress(request.childId.toString()))
        assertEquals(before.session, family.getSession(request.childId.toString()))
    }

    @Test fun revokedGrantRollsBackReaderBeforePublishingOrPreparing() = runBlocking {
        var checks = 0
        var published = false
        var prepared = false
        val before = state
        try {
            commitParentAudioReaderChange(request, readers, at, {
                if (++checks == 2) throw ParentOperationRejectedException()
            }, { published = true }, { prepared = true })
            fail("Expired parent access must not commit a reader")
        } catch (_: ParentOperationRejectedException) { }
        assertEquals(2, checks)
        assertFalse(published)
        assertFalse(prepared)
        assertNull(readers.selection(request.childId.toString()))
        assertEquals(before, state)
        assertEquals(before.progress, family.getProgress(request.childId.toString()))
    }

    @Test fun cancelledPreparationPropagatesWithoutDeletingTheCommittedReaderOrProgress() = runBlocking {
        val before = state
        try {
            commitParentAudioReaderChange(request, readers, at, {},
                { state = state.withSavedAudioReader(request, it) }, { throw CancellationException("Fixture cancel") })
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
        assertEquals(AudioReader.SUDAIS, readers.selection(request.childId.toString())!!.reader)
        assertEquals(before.progress, family.getProgress(request.childId.toString()))
        assertFalse(state.fatalStorageError)
    }

    @Test fun staleEpochOrDifferentChildCannotReceiveTheCompletedPreference() = runBlocking {
        val saved = readers.save(request.childId.toString(), request.reader, at) {}
        val expired = state.copy(securityEpoch = 8, parentOpen = false)
        assertSame(expired, expired.withSavedAudioReader(request, saved))
        val other = family.createChild("Other fixture", AgeBand.AGES_4_TO_6)
        val switched = state.copy(profiles = family.listChildren(), selectedChildId = other.id,
            childConfiguration = family.getChildConfiguration(other.id))
        assertSame(switched, switched.withSavedAudioReader(request, saved))
        assertNull(readers.selection(other.id))
    }

    @Test fun databaseFailuresAreNotSwallowedAsAnOptionalSourceFailure() = runBlocking {
        val failures = listOf(SQLiteDatabaseCorruptException("Synthetic corruption"),
            SQLiteCantOpenDatabaseException("Synthetic unavailable database"),
            SQLiteConstraintException("Synthetic constraint failure"),
            SQLiteDiskIOException("Synthetic storage I/O failure"),
            SQLiteException("Synthetic database failure"), ParentOperationRejectedException())
        for (failure in failures) {
            try {
                commitParentAudioReaderChange(request, readers, at, {}, {}, { throw failure })
                fail("Authoritative storage/authorization failure must propagate")
            } catch (caught: Exception) { assertSame(failure, caught) }
        }
    }
}
