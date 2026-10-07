package com.qurangarden.app.sync

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URI
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

data class CloudCredentials(val endpoint: String, val familyId: String, val bearerToken: String) {
    fun validate(): CloudCredentials = apply {
        val uri = URI(endpoint)
        require(endpoint.length <= 2048 && uri.scheme == "https" && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.query == null && uri.fragment == null && (uri.port == -1 || uri.port in 1..65535)) {
            "Cloud endpoint must be an HTTPS URL without credentials, query or fragment."
        }
        require(UUID.fromString(familyId).toString() == familyId)
        require(bearerToken.length in 16..4096 && bearerToken.all { it.code in 33..126 }) {
            "Invalid cloud access token."
        }
    }
    override fun toString(): String = "CloudCredentials(endpoint=$endpoint, familyId=$familyId, bearerToken=<redacted>)"
}

data class CloudSyncReceipt(val completedAtMillis: Long, val remoteRevision: String)

/** Opt-in only; credentials are device-bound and never included in portable family snapshots. */
class CloudSyncVault(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val aad = "QuranGarden.cloud-credentials.v1".toByteArray(Charsets.UTF_8)

    @Synchronized
    fun isEnabled(): Boolean = preferences.getBoolean(CONSENT, false)

    @Synchronized
    fun read(): CloudCredentials? {
        if (!isEnabled()) return null
        try {
            val serialized = checkNotNull(preferences.getString(RECORD, null)) { "Cloud credentials are missing." }
            require(serialized.length <= 24_000)
            val envelope = JSONObject(serialized)
            check(envelope.getInt("version") == 1)
            val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
            val ciphertext = Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)
            require(iv.size == 12 && ciphertext.size in 16..16_384)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, existingKey(), GCMParameterSpec(128, iv)); cipher.updateAAD(aad)
            val plaintext = cipher.doFinal(ciphertext)
            return try {
                val value = JSONObject(String(plaintext, Charsets.UTF_8))
                CloudCredentials(value.getString("endpoint"), value.getString("familyId"),
                    value.getString("bearerToken")).validate()
            } finally { plaintext.fill(0) }
        } catch (failure: Exception) {
            throw IllegalStateException("Cloud credentials could not be unlocked; synchronization is unavailable.", failure)
        }
    }

    @SuppressLint("UseKtx") // A failed durable commit must not report consent or credentials saved.
    @Synchronized
    fun configure(credentials: CloudCredentials, parentAuthorized: Boolean, consent: Boolean) {
        require(parentAuthorized && consent) { "Fresh parent authorization and explicit cloud consent are required." }
        credentials.validate()
        if (isEnabled()) read() // Damage cannot be silently replaced with a fresh record.
        val payload = JSONObject().put("endpoint", credentials.endpoint).put("familyId", credentials.familyId)
            .put("bearerToken", credentials.bearerToken).toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, existingOrCreateKey()); cipher.updateAAD(aad)
        val encrypted = try { cipher.doFinal(payload) } finally { payload.fill(0) }
        val envelope = JSONObject().put("version", 1).put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP)).toString()
        check(preferences.edit().putString(RECORD, envelope).putBoolean(CONSENT, true)
            .remove(LAST_SYNC).remove(LAST_REVISION).commit()) { "Cloud settings did not commit." }
    }

    @SuppressLint("UseKtx") // Checked commit preserves accurate success reporting.
    @Synchronized
    fun markSuccessful(expected: CloudCredentials, receipt: CloudSyncReceipt) {
        require(receipt.completedAtMillis >= 0 && receipt.remoteRevision.matches(Regex("\"[0-9]{1,19}\"")))
        check(isEnabled() && read() == expected) { "Cloud consent or account changed during synchronization." }
        check(preferences.edit().putLong(LAST_SYNC, receipt.completedAtMillis)
            .putString(LAST_REVISION, receipt.remoteRevision).commit()) { "Sync receipt did not commit." }
    }

    @Synchronized
    fun receipt(): CloudSyncReceipt? {
        if (!isEnabled() || !preferences.contains(LAST_SYNC)) return null
        val revision = preferences.getString(LAST_REVISION, null) ?: return null
        return CloudSyncReceipt(preferences.getLong(LAST_SYNC, 0), revision)
    }

    @SuppressLint("UseKtx") // Revocation is a checked, durable operation.
    @Synchronized
    fun revoke(parentAuthorized: Boolean) {
        require(parentAuthorized) { "Fresh parent authorization is required." }
        check(preferences.edit().clear().commit()) { "Cloud revocation did not commit." }
        val store = keyStore()
        if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS)
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun existingKey(): SecretKey = checkNotNull(keyStore().getKey(ALIAS, null) as? SecretKey)
    private fun existingOrCreateKey(): SecretKey {
        val existing = keyStore().getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    companion object {
        private const val ALIAS = "quran-garden-cloud-vault-v1"
        private const val PREFERENCES = "family-cloud-vault"
        private const val RECORD = "encrypted-record"
        private const val CONSENT = "parent-cloud-consent"
        private const val LAST_SYNC = "last-successful-sync"
        private const val LAST_REVISION = "last-remote-revision"
    }
}
