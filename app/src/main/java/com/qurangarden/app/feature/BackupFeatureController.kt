package com.qurangarden.app.feature

import android.content.Context
import android.net.Uri
import com.qurangarden.app.data.QuranGardenDatabase
import com.qurangarden.app.sync.*
import com.qurangarden.core.quran.QuranCatalog
import com.qurangarden.core.sync.*
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

enum class DocumentKind { EXPORT, IMPORT }
data class DocumentRequest(val id: String, val kind: DocumentKind, val filename: String)

/** Transient secrets are never saved in Compose state, a Bundle, Room, or a backup. */
class BackupFeatureController(
    private val context: Context,
    private val database: QuranGardenDatabase,
    private val scope: CoroutineScope,
    private val quran: () -> QuranCatalog?,
    private val authorized: () -> Boolean,
    private val requestParent: () -> Unit,
    private val afterRestore: suspend () -> Unit,
    private val securityEpoch: () -> Int,
) : BackupSyncPanelActions, SupabaseAuthPanelActions {
    private val mutable = MutableStateFlow(BackupSyncPanelModel())
    val state: StateFlow<BackupSyncPanelModel> = mutable.asStateFlow()
    private val authMutable = MutableStateFlow(SupabaseAuthPanelModel())
    val authState: StateFlow<SupabaseAuthPanelModel> = authMutable.asStateFlow()
    private val requests = MutableSharedFlow<DocumentRequest>(extraBufferCapacity = 1)
    val documentRequests: SharedFlow<DocumentRequest> = requests.asSharedFlow()
    private val vault = SupabaseSessionVault(context)
    private var project: SupabaseProject? = null
    private var pending: PendingDocument? = null
    private var preview: RestorePreview? = null
    @Volatile private var operation: Job? = null
    @Volatile private var operationEpoch: Int? = null
    private var expiry: Job? = null

    suspend fun initialize() {
        project = withContext(Dispatchers.IO) {
            try {
                context.assets.open("sync/supabase.json").use { stream ->
                    val bytes = stream.readBytes().also { require(it.size <= 8192) }
                    val json = JSONObject(bytes.toString(Charsets.UTF_8))
                    SupabaseProject(json.getString("url"), json.getString("publishableKey")).validate()
                }
            } catch (_: java.io.FileNotFoundException) { null }
        }
        refreshAuthorization()
    }

    private fun authorizedOperation() = authorized() && operationEpoch == securityEpoch() && operation?.isActive == true
    private fun commitGuard() { check(authorizedOperation()) { "Parent authorization changed during operation." } }
    private fun store(expectedCloud: SupabaseCloudCredentials? = null) =
        RoomFamilySyncStore(database, checkNotNull(quran())) {
            if (!authorizedOperation()) false else {
                if (expectedCloud != null && !currentCloudMatches(expectedCloud)) throw CloudSessionChanged()
                true
            }
        }
    private fun currentCloudMatches(expected: SupabaseCloudCredentials): Boolean =
        try { vault.isEnabled() && vault.read() == expected } catch (_: Exception) { false }
    private suspend fun requireCurrentCloud(expected: SupabaseCloudCredentials) {
        requireAuthorized()
        if (!currentCloudMatches(expected)) throw CloudSessionChanged()
    }

    fun refreshAuthorization() {
        val credentials = try { vault.read() } catch (_: Exception) { null }
        val ready = project != null
        val existingStatus = authMutable.value.status
        authMutable.update { it.copy(configurationReady = ready, parentAuthorized = authorized(),
            localSettingsPresent = vault.isEnabled(),
            accountEmail = if (authorized()) credentials?.session?.email else null,
            status = when {
                !ready -> SupabaseAuthPanelStatus.UNCONFIGURED
                credentials != null -> SupabaseAuthPanelStatus.SIGNED_IN
                existingStatus == SupabaseAuthPanelStatus.EMAIL_CONFIRMATION_REQUIRED -> existingStatus
                else -> SupabaseAuthPanelStatus.SIGNED_OUT
            }) }
        mutable.update { it.copy(parentAuthorized = authorized(), configurationReady = ready,
            accountEmail = if (authorized()) credentials?.session?.email else null,
            syncStatus = when { operation?.isActive == true -> SyncPanelStatus.SYNCING
                credentials != null -> SyncPanelStatus.READY
                !ready -> SyncPanelStatus.SETUP_REQUIRED
                else -> SyncPanelStatus.OFF },
            lastSyncedAt = vault.receipt()?.completedAtMillis?.let(Instant::ofEpochMilli)) }
    }

    override fun requestParentAccess() = requestParent()

    override fun exportEncryptedBackup(passphrase: CharArray) = beginDocument(DocumentKind.EXPORT, passphrase)
    override fun selectEncryptedBackup(passphrase: CharArray) = beginDocument(DocumentKind.IMPORT, passphrase)
    private fun beginDocument(kind: DocumentKind, passphrase: CharArray) {
        if (!authorized() || pending != null || operation?.isCompleted == false) {
            passphrase.fill('\u0000'); requestParent(); return
        }
        try { EncryptedFamilyBackup.checkPassphrase(passphrase) }
        catch (_: Exception) { passphrase.fill('\u0000'); error(BackupPanelError.INVALID_PASSPHRASE); return }
        val id = UUID.randomUUID().toString()
        pending = PendingDocument(id, kind, passphrase)
        scheduleExpiry()
        scope.launch { requests.emit(DocumentRequest(id, kind, "QuranGarden-${Instant.now().epochSecond}.qge")) }
    }

    fun onDocumentResult(id: String, uri: Uri?) {
        val saved = pending?.takeIf { it.id == id } ?: return
        if (uri == null) { clearPending(); return }
        saved.uri = uri
        // A system document picker backgrounds the Activity. Parent authority must be renewed
        // after returning; a picker result never authorizes a Room import or an export by itself.
        if (!authorized()) requestParent() else processPending()
    }

    fun onParentUnlocked() {
        refreshAuthorization()
        if (pending?.uri != null && authorized()) processPending()
    }

    private fun processPending() {
        val saved = pending ?: return
        val uri = saved.uri ?: return
        runOperation {
            try {
                if (saved.kind == DocumentKind.EXPORT) {
                    val snapshot = store().snapshot()
                    val encrypted = withContext(Dispatchers.IO) { EncryptedFamilyBackup.encrypt(snapshot, saved.passphrase) }
                    try {
                        requireAuthorized()
                        withContext(Dispatchers.IO) {
                            requireAuthorized()
                            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(encrypted) }
                        }
                    } finally { encrypted.fill(0) }
                    mutable.update { it.copy(error = null) }
                } else {
                    val encrypted = withContext(Dispatchers.IO) { readBounded(uri) }
                    val incoming = try {
                        withContext(Dispatchers.IO) { EncryptedFamilyBackup.decrypt(encrypted, saved.passphrase) }
                    } finally { encrypted.fill(0) }
                    requireAuthorized()
                    incoming.validateCanonicalAyahs(checkNotNull(quran()))
                    showPreview(incoming)
                }
            } finally { if (pending === saved) clearPending() else saved.passphrase.fill('\u0000') }
        }
    }

    private fun readBounded(uri: Uri): ByteArray {
        require(uri.scheme == "content")
        return checkNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(output.size() <= EncryptedFamilyBackup.MAX_FILE_BYTES - count)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    }

    private suspend fun showPreview(incoming: FamilySnapshot, expectedCloud: SupabaseCloudCredentials? = null) {
        val local = store(expectedCloud).snapshot()
        requireAuthorized()
        if (expectedCloud != null) requireCurrentCloud(expectedCloud)
        val id = UUID.randomUUID().toString()
        preview = RestorePreview(id, incoming, expectedCloud)
        mutable.update { it.copy(error = null, preview = BackupPreviewPanelModel(id, incoming.familyId,
            Instant.ofEpochMilli(incoming.createdAtMillis), incoming.children.size, incoming.progress.size,
            incoming.sessions.size, local.familyId != incoming.familyId,
            adoptsOriginalFamily = local.familyId != incoming.familyId && local.children.isEmpty() && local.tombstones.isEmpty())) }
        scheduleExpiry()
    }

    override fun confirmRestore(previewId: String, approvedForeignImport: Boolean) = runOperation {
        val saved = preview?.takeIf { it.id == previewId } ?: return@runOperation
        val incoming = saved.snapshot
        val scopedStore = store(saved.cloudCredentials)
        val local = scopedStore.snapshot()
        requireAuthorized()
        val adopt = local.familyId != incoming.familyId && local.children.isEmpty() && local.tombstones.isEmpty()
        scopedStore.restore(incoming, approvedForeignImport, adoptForeignFamily = adopt)
        cancelRestore()
        afterRestore()
    }
    override fun cancelRestore() { preview = null; mutable.update { it.copy(preview = null) } }

    override fun signUp(email: String, password: CharArray, consent: Boolean) = authenticate(true, email, password, consent)
    override fun signIn(email: String, password: CharArray, consent: Boolean) = authenticate(false, email, password, consent)
    private fun authenticate(signUp: Boolean, email: String, password: CharArray, consent: Boolean) {
        if (!authorized() || !consent || operation?.isCompleted == false) {
            password.fill('\u0000'); requestParent(); return
        }
        val config = project
        if (config == null) { password.fill('\u0000'); authError(SupabaseAuthPanelError.CONFIGURATION); return }
        if (email.length !in 3..254 || !email.contains('@')) {
            password.fill('\u0000'); authError(SupabaseAuthPanelError.INVALID_EMAIL); return
        }
        if (password.size !in 8..256) { password.fill('\u0000'); authError(SupabaseAuthPanelError.INVALID_PASSWORD); return }
        runOperation(password) {
            cancelRestore()
            authMutable.update { it.copy(status = SupabaseAuthPanelStatus.SIGNING_IN, error = null) }
            try {
                val client = SupabaseAuthClient(config)
                val result = if (signUp) client.signUp(email.trim(), password) else client.signIn(email.trim(), password)
                requireAuthorized()
                when (result) {
                    is SupabaseAuthResult.Session -> withContext(Dispatchers.IO) {
                        requireAuthorized(); vault.configure(config, result.session, authorized(), consent, guard = ::commitGuard)
                    }
                    SupabaseAuthResult.ConfirmationRequired -> authMutable.update {
                        it.copy(status = SupabaseAuthPanelStatus.EMAIL_CONFIRMATION_REQUIRED)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: SupabaseRequestException) { authError(when {
                failure.status == -1 -> SupabaseAuthPanelError.NETWORK
                failure.status == 429 -> SupabaseAuthPanelError.RATE_LIMITED
                failure.status in 400..403 -> SupabaseAuthPanelError.INVALID_CREDENTIALS
                else -> SupabaseAuthPanelError.SERVER
            }) }
            catch (_: Exception) { authError(SupabaseAuthPanelError.SERVER) }
            finally { password.fill('\u0000') }
        }
    }

    override fun syncNow(passphrase: CharArray) {
        if (!authorized() || operation?.isCompleted == false) { passphrase.fill('\u0000'); requestParent(); return }
        runOperation(passphrase) {
            try {
                EncryptedFamilyBackup.checkPassphrase(passphrase)
                val credentials = currentCredentials()
                val local = store(credentials).snapshot()
                requireCurrentCloud(credentials)
                var transport = EncryptedSupabaseCloudTransport(credentials.project, credentials.session, local.familyId)
                val remoteFamily = transport.peekRemoteFamily()
                requireCurrentCloud(credentials)
                if (remoteFamily != null && remoteFamily != local.familyId) {
                    // An account's cloud family is immutable. Importing it into an existing
                    // different local family would only repeat this conflict on every sync.
                    if (local.children.isNotEmpty() || local.tombstones.isNotEmpty()) {
                        error(BackupPanelError.WRONG_FAMILY)
                        return@runOperation
                    }
                    transport = EncryptedSupabaseCloudTransport(credentials.project, credentials.session, remoteFamily)
                    val remote = checkNotNull(transport.fetch())
                    requireCurrentCloud(credentials)
                    val incoming = try {
                        withContext(Dispatchers.IO) { EncryptedFamilyBackup.decrypt(remote.bytes, passphrase) }
                    } finally { remote.bytes.fill(0) }
                    if (incoming.familyId != remoteFamily) {
                        error(BackupPanelError.WRONG_FAMILY)
                        return@runOperation
                    }
                    incoming.validateCanonicalAyahs(checkNotNull(quran()))
                    showPreview(incoming, credentials)
                    return@runOperation
                }
                val expected = credentials
                val receipt = FamilyCloudSynchronizer(store(expected), transport, local.familyId) {
                    authorizedOperation() && currentCloudMatches(expected)
                }.synchronize(passphrase)
                requireAuthorized()
                vault.markSuccessful(expected, receipt, guard = ::commitGuard)
                afterRestore()
                mutable.update { it.copy(error = null) }
            } finally { passphrase.fill('\u0000') }
        }
    }

    override fun signOut() = runOperation {
        val credentials = try { vault.read() } catch (_: Exception) { null }
        try { if (credentials != null) SupabaseAuthClient(credentials.project).signOut(credentials.session) }
        finally { requireAuthorized(); vault.revoke(authorized(), guard = ::commitGuard); cancelRestore() }
    }
    override fun disconnectCloud() = runOperation {
        requireAuthorized(); vault.revoke(authorized(), guard = ::commitGuard); cancelRestore()
    }
    override fun clearLocalCloudSettings() = disconnectCloud()
    override fun deleteParentAccount(confirmationEmail: String) = runOperation {
        val credentials = currentCredentials()
        require(confirmationEmail.trim().equals(credentials.session.email, ignoreCase = true)) {
            "Confirm the currently signed-in parent account."
        }
        val local = store().snapshot()
        requireAuthorized()
        val remote = EncryptedSupabaseCloudTransport(credentials.project, credentials.session, local.familyId)
        val familyId = remote.peekRemoteFamily() ?: local.familyId
        requireAuthorized()
        SupabaseAuthClient(credentials.project).deleteAccount(credentials.session, familyId)
        requireAuthorized()
        vault.revoke(authorized(), guard = ::commitGuard)
        cancelRestore()
    }

    private suspend fun currentCredentials(): SupabaseCloudCredentials {
        var credentials = withContext(Dispatchers.IO) { checkNotNull(vault.read()) { "Parent account required." } }
        requireAuthorized()
        if (credentials.session.needsRefresh()) {
            val refreshed = SupabaseAuthClient(credentials.project).refresh(credentials.session)
            requireAuthorized()
            vault.replaceSession(credentials, refreshed, authorized(), guard = ::commitGuard)
            credentials = checkNotNull(vault.read())
        }
        return credentials
    }
    override fun configureCloud(endpoint: String, bearerToken: CharArray, consent: Boolean) {
        bearerToken.fill('\u0000'); authError(SupabaseAuthPanelError.CONFIGURATION)
    }

    fun onBackground() {
        // The only exception is a bounded, explicitly launched document-picker request. Its
        // result still requires a fresh PIN. Cloud operations and decrypted previews end here.
        operation?.cancel(); cancelRestore(); refreshAuthorization()
    }
    fun close() { operation?.cancel(); clearPending(); expiry?.cancel(); cancelRestore() }
    private fun clearPending() { pending?.passphrase?.fill('\u0000'); pending = null }
    private fun scheduleExpiry() {
        expiry?.cancel()
        expiry = scope.launch { delay(5 * 60_000); clearPending(); cancelRestore() }
    }
    private suspend fun requireAuthorized() {
        currentCoroutineContext().ensureActive()
        commitGuard()
    }
    private fun error(value: BackupPanelError) { mutable.update { it.copy(error = value) } }
    private fun authError(value: SupabaseAuthPanelError) { authMutable.update { it.copy(status = SupabaseAuthPanelStatus.ERROR, error = value) } }
    private fun runOperation(secret: CharArray? = null, block: suspend () -> Unit) {
        if (!authorized() || operation?.isCompleted == false) {
            secret?.fill('\u0000'); requestParent(); return
        }
        val expectedEpoch = securityEpoch()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            operationEpoch = expectedEpoch
            mutable.update { it.copy(busy = true, error = null) }; authMutable.update { it.copy(busy = true) }
            try { requireAuthorized(); block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: CloudSessionChanged) { cancelRestore(); error(BackupPanelError.AUTHORIZATION) }
            catch (_: javax.crypto.AEADBadTagException) { error(BackupPanelError.INVALID_FILE) }
            catch (_: java.io.IOException) { error(BackupPanelError.NETWORK) }
            catch (failure: SupabaseRequestException) { error(when {
                failure.status == -1 -> BackupPanelError.NETWORK
                failure.status in 401..403 -> BackupPanelError.AUTHORIZATION
                else -> BackupPanelError.SERVER
            }) }
            catch (_: IllegalArgumentException) { error(BackupPanelError.INVALID_FILE) }
            catch (_: Exception) { error(if (authorized()) BackupPanelError.STORAGE else BackupPanelError.AUTHORIZATION) }
            finally {
                if (operation === currentCoroutineContext()[Job]) {
                    operationEpoch = null
                    operation = null
                    mutable.update { it.copy(busy = false) }; authMutable.update { it.copy(busy = false) }
                    refreshAuthorization()
                }
            }
        }
        // A cancelled lazy job may never enter the operation body or its finally block.
        // The transferred credential still has to be cleared in that case.
        job.invokeOnCompletion { secret?.fill('\u0000') }
        operation = job
        job.start()
    }
    private data class PendingDocument(val id: String, val kind: DocumentKind, val passphrase: CharArray, var uri: Uri? = null)
    private data class RestorePreview(val id: String, val snapshot: FamilySnapshot,
        val cloudCredentials: SupabaseCloudCredentials? = null)
    private class CloudSessionChanged : IllegalStateException("Cloud account or consent changed during operation.")
}
