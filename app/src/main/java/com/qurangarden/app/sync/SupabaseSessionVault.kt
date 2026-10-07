package com.qurangarden.app.sync

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

data class SupabaseCloudCredentials(val project: SupabaseProject, val session: SupabaseSession) {
    fun validate(): SupabaseCloudCredentials = apply { project.validate(); session.validate() }
    override fun toString(): String = "SupabaseCloudCredentials(project=${project.url}, tokens=<redacted>)"
}

/** Injectable keys permit storage/tampering tests; production uses device-bound AndroidKeyStore. */
interface SupabaseVaultKeys {
    fun existing(): SecretKey?
    fun existingOrCreate(): SecretKey
    fun delete()
}

class SupabaseSessionVault(context: Context, private val keys: SupabaseVaultKeys = AndroidSupabaseVaultKeys()) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val aad = "QuranGarden.supabase-session.v1".toByteArray(Charsets.UTF_8)

    @Synchronized fun isEnabled(): Boolean = preferences.getBoolean(CONSENT, false)

    @Synchronized
    fun read(): SupabaseCloudCredentials? {
        if (!isEnabled()) return null
        try {
            val serialized = checkNotNull(preferences.getString(RECORD, null)) { "Cloud session is missing." }
            require(serialized.length <= 65_536)
            val envelope = JSONObject(serialized)
            require(envelope.getInt("version") == 1)
            val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
            val encrypted = Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)
            require(iv.size == 12 && encrypted.size in 16..32_768)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, checkNotNull(keys.existing()), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad)
            val payload = cipher.doFinal(encrypted)
            return try {
                val value = JSONObject(String(payload, Charsets.UTF_8))
                SupabaseCloudCredentials(SupabaseProject(value.getString("url"), value.getString("publishableKey")),
                    SupabaseSession(value.getString("userId"), value.getString("email"), value.getString("accessToken"),
                        value.getString("refreshToken"), value.getLong("expiresAtMillis"))).validate()
            } finally { payload.fill(0) }
        } catch (_: Exception) {
            // A JSON/URI/key-store exception can include private record material in its text.
            throw IllegalStateException("Cloud session could not be unlocked; sign-in is unavailable.")
        }
    }

    @SuppressLint("UseKtx") // Consent is granted only after a successful durable commit.
    @Synchronized
    fun configure(project: SupabaseProject, session: SupabaseSession, parentAuthorized: Boolean, consent: Boolean,
        guard: () -> Unit = {}) {
        guard()
        require(parentAuthorized && consent) { "Fresh parent authorization and explicit cloud consent are required." }
        val credentials = SupabaseCloudCredentials(project, session).validate()
        if (isEnabled()) read() // Never silently replace damage or a missing device key.
        val envelope = encode(credentials)
        val edit = preferences.edit().putString(RECORD, envelope).putBoolean(CONSENT, true)
            .remove(LAST_SYNC).remove(LAST_REVISION)
        guard() // Encryption can outlast the parent's authorization or operation epoch.
        check(edit.commit()) { "Cloud session did not commit." }
    }

    /** Refresh-token rotation must be persisted before another request reuses the session. */
    @SuppressLint("UseKtx") // Refresh durability must be observed by the caller.
    @Synchronized
    fun replaceSession(expected: SupabaseCloudCredentials, session: SupabaseSession, parentAuthorized: Boolean,
        guard: () -> Unit = {}) {
        guard()
        require(parentAuthorized) { "Fresh parent authorization is required." }
        check(read() == expected) { "Cloud consent or account changed during token refresh." }
        require(session.userId == expected.session.userId) { "Cloud account changed during token refresh." }
        val envelope = encode(SupabaseCloudCredentials(expected.project, session).validate())
        check(read() == expected) { "Cloud consent or account changed during token refresh." }
        val edit = preferences.edit().putString(RECORD, envelope)
        guard()
        check(edit.commit()) { "Refreshed cloud session did not commit." }
    }

    @SuppressLint("UseKtx") // A sync receipt cannot outlive changed account or consent.
    @Synchronized
    fun markSuccessful(expected: SupabaseCloudCredentials, receipt: CloudSyncReceipt, guard: () -> Unit = {}) {
        guard()
        require(receipt.completedAtMillis >= 0 && receipt.remoteRevision.matches(Regex("\"[1-9][0-9]{0,18}\"")))
        check(read() == expected) { "Cloud consent or account changed during synchronization." }
        val edit = preferences.edit().putLong(LAST_SYNC, receipt.completedAtMillis)
            .putString(LAST_REVISION, receipt.remoteRevision)
        guard()
        check(edit.commit()) { "Cloud sync receipt did not commit." }
    }

    @Synchronized fun receipt(): CloudSyncReceipt? {
        if (!isEnabled() || !preferences.contains(LAST_SYNC)) return null
        val revision = preferences.getString(LAST_REVISION, null) ?: return null
        return CloudSyncReceipt(preferences.getLong(LAST_SYNC, 0), revision)
    }

    /** This revokes this device's consent and tokens; it does not erase the remote family backup. */
    @SuppressLint("UseKtx") // Consent must be durably removed before deleting its device-bound key.
    @Synchronized fun revoke(parentAuthorized: Boolean, guard: () -> Unit = {}) {
        guard()
        require(parentAuthorized) { "Fresh parent authorization is required." }
        val edit = preferences.edit().clear()
        guard()
        check(edit.commit()) { "Cloud revocation did not commit." }
        keys.delete()
    }

    private fun encode(credentials: SupabaseCloudCredentials): String {
        val session = credentials.session
        val payload = JSONObject().put("url", credentials.project.url).put("publishableKey", credentials.project.publishableKey)
            .put("userId", session.userId).put("email", session.email).put("accessToken", session.accessToken)
            .put("refreshToken", session.refreshToken).put("expiresAtMillis", session.expiresAtMillis)
            .toString().toByteArray(Charsets.UTF_8)
        require(payload.size <= 32_752)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keys.existingOrCreate()); cipher.updateAAD(aad)
        val encrypted = try { cipher.doFinal(payload) } finally { payload.fill(0) }
        return JSONObject().put("version", 1).put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP)).toString()
    }

    companion object {
        internal const val PREFERENCES = "supabase-session-vault"
        internal const val RECORD = "encrypted-record"
        private const val CONSENT = "parent-cloud-consent"
        private const val LAST_SYNC = "last-successful-sync"
        private const val LAST_REVISION = "last-remote-revision"
    }
}

internal class AndroidSupabaseVaultKeys : SupabaseVaultKeys {
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    override fun existing(): SecretKey? = store().getKey(ALIAS, null) as? SecretKey
    override fun existingOrCreate(): SecretKey = existing() ?: KeyGenerator.getInstance(
        KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
        init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build())
    }.generateKey()
    override fun delete() { val store = store(); if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS) }
    companion object { private const val ALIAS = "quran-garden-supabase-session-v1" }
}
