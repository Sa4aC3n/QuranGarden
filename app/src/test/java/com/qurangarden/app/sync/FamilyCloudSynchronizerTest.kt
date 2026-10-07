package com.qurangarden.app.sync

import com.qurangarden.core.sync.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FamilyCloudSynchronizerTest {
    private val family = "00000000-0000-4000-8000-000000000001"
    private val device = "00000000-0000-4000-8000-000000000002"
    private fun empty() = FamilySnapshot(familyId = family, deviceId = device, sequence = 0,
        createdAtMillis = 1, children = emptyList(), progress = emptyList(), attempts = emptyList(),
        sessions = emptyList(), unlocks = emptyList())
    private class MemoryStore(var value: FamilySnapshot, val onSnapshot: () -> Unit = {}) : FamilySyncStore {
        var merges = 0
        override suspend fun snapshot(): FamilySnapshot { onSnapshot(); return value }
        override suspend fun mergeAtomically(incoming: FamilySnapshot): FamilySnapshot {
            merges++; value = FamilySnapshotMerger.merge(value, incoming); return value
        }
    }
    private class Remote(var upstream: EncryptedRemoteSnapshot? = null) : EncryptedCloudTransport {
        var fetches = 0; var puts = 0; var conflicts = 0
        var putBytes: ByteArray? = null
        override suspend fun fetch(): EncryptedRemoteSnapshot? { fetches++; return upstream }
        override suspend fun put(bytes: ByteArray, expectedRevision: String?): CloudPutResult {
            puts++
            if (conflicts-- > 0) return CloudPutResult.Conflict
            putBytes = bytes.copyOf(); return CloudPutResult.Written("\"2\"")
        }
    }

    @Test fun explicitSyncWritesAuthenticatedEncryptedSnapshotAndReturnsReceipt() = runBlocking {
        val remote = Remote(); val store = MemoryStore(empty()); val phrase = "separate family phrase".toCharArray()
        val result = FamilyCloudSynchronizer(store, remote, family) { true }.synchronize(phrase)
        assertEquals("\"2\"", result.remoteRevision)
        assertEquals(store.value, EncryptedFamilyBackup.decrypt(checkNotNull(remote.putBytes), phrase))
        assertEquals(1, remote.puts)
    }

    @Test fun authorizationRevokedDuringSnapshotPreventsNetworkRequests() = runBlocking {
        var allowed = true
        val store = MemoryStore(empty()) { allowed = false }
        val remote = Remote()
        rejects { FamilyCloudSynchronizer(store, remote, family) { allowed }.synchronize("separate family phrase".toCharArray()) }
        assertEquals(0, remote.fetches); assertEquals(0, remote.puts)
    }

    @Test fun authorizationRevokedDuringEncryptionPreventsPutAndClearsPendingBytes() = runBlocking {
        val store = MemoryStore(empty()); val remote = Remote()
        var checks = 0
        // A first upload has checks at start, after initial snapshot, after fetch,
        // before encryption, immediately before PUT. Expiry at that last boundary blocks PUT.
        rejects { FamilyCloudSynchronizer(store, remote, family) { ++checks < 5 }
            .synchronize("separate family phrase".toCharArray()) }
        assertEquals(1, remote.fetches); assertEquals(0, remote.puts)
    }

    @Test fun repeatedRevisionConflictsNeverBlindlyOverwriteCloud() = runBlocking {
        val remote = Remote().also { it.conflicts = 4 }; val store = MemoryStore(empty())
        rejects { FamilyCloudSynchronizer(store, remote, family) { true }.synchronize("separate family phrase".toCharArray()) }
        assertEquals(3, remote.fetches); assertEquals(3, remote.puts)
        assertNull(remote.putBytes); assertEquals(empty(), store.value)
    }

    @Test fun remoteFamilyMismatchFailsBeforeLocalMergeOrUpload() = runBlocking {
        val phrase = "separate family phrase".toCharArray()
        val foreign = empty().copy(familyId = "00000000-0000-4000-8000-000000000099")
        val remote = Remote(EncryptedRemoteSnapshot("\"1\"", EncryptedFamilyBackup.encrypt(foreign, phrase)))
        val store = MemoryStore(empty())
        rejects { FamilyCloudSynchronizer(store, remote, family) { true }.synchronize(phrase) }
        assertEquals(0, store.merges); assertEquals(0, remote.puts)
    }

    private suspend fun rejects(block: suspend () -> Any?) {
        try { block(); fail("Synchronization should refuse invalid or unauthorized work.") }
        catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }
}
