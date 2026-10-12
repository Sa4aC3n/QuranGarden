package com.qurangarden.app.sync

import com.qurangarden.core.sync.EncryptedFamilyBackup
import com.qurangarden.core.sync.FamilySyncStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** One explicit parent action. The passphrase is not retained and no worker autostarts. */
class FamilyCloudSynchronizer(private val store: FamilySyncStore, private val remote: EncryptedCloudTransport,
    private val familyId: String, private val isAuthorizedAndConsented: () -> Boolean) {
    suspend fun synchronize(passphrase: CharArray): CloudSyncReceipt = withContext(Dispatchers.IO) {
        EncryptedFamilyBackup.checkPassphrase(passphrase)
        repeat(3) {
            allowed()
            require(store.snapshot().familyId == familyId) { "Cloud account belongs to a different family." }
            allowed()
            val upstream = remote.fetch()
            allowed()
            val local = if (upstream == null) store.snapshot() else {
                val incoming = EncryptedFamilyBackup.decrypt(upstream.bytes, passphrase)
                require(incoming.familyId == familyId) { "Remote backup belongs to a different family." }
                allowed()
                store.mergeAtomically(incoming)
            }
            require(local.familyId == familyId)
            allowed()
            val encrypted = EncryptedFamilyBackup.encrypt(local, passphrase)
            val result = try {
                allowed() // Encryption can outlast parent authorization or consent.
                remote.put(encrypted, upstream?.revision)
            } finally { encrypted.fill(0) }
            allowed()
            if (result is CloudPutResult.Written) {
                return@withContext CloudSyncReceipt(System.currentTimeMillis(), result.revision)
            }
            // CAS conflict: re-read and merge current evidence; never blindly overwrite the cloud.
        }
        throw IllegalStateException("Cloud changed repeatedly. Local data is safe; synchronize again later.")
    }

    private suspend fun allowed() {
        coroutineContext.ensureActive()
        check(isAuthorizedAndConsented()) { "Fresh parent authorization and cloud consent are required." }
    }
}
