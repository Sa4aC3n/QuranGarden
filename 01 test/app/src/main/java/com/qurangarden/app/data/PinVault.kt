package com.qurangarden.app.data

import android.content.Context
import android.annotation.SuppressLint
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** A damaged/missing encryption key must keep the parent zone locked, never clear the PIN. */
class PinVaultException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/** Contains the caller's hashed credential and durable throttle metadata; never a plaintext PIN. */
class PinVault internal constructor(context: Context, private val keySource: VaultKeySource) {
    constructor(context: Context) : this(context, AndroidKeyStoreKeySource())

    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val associatedData = "QuranGarden.parent-credential.v1".toByteArray(Charsets.UTF_8)

    @Synchronized
    fun read(): String? {
        if (!preferences.contains(RECORD)) return null
        try {
            val envelope = JSONObject(checkNotNull(preferences.getString(RECORD, null)))
            check(envelope.getInt("version") == 1) { "Unsupported vault version." }
            val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
            val ciphertext = Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)
            check(iv.size == 12 && ciphertext.size >= 16) { "Invalid encrypted vault envelope." }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keySource.existing(), GCMParameterSpec(128, iv))
            cipher.updateAAD(associatedData)
            val payload = cipher.doFinal(ciphertext)
            return try {
                String(payload, Charsets.UTF_8).also { validateMetadata(it) }
            } finally {
                payload.fill(0)
            }
        } catch (failure: Exception) {
            throw PinVaultException("Parent credential cannot be unlocked. Recovery needs parent authorization.", failure)
        }
    }

    /** A synchronous durable commit also persists the latest failed-attempt/lockout state. */
    @SuppressLint("UseKtx") // Boolean commit result is mandatory for fail-closed durable credentials.
    @Synchronized
    fun write(serialized: String) {
        try {
            validateMetadata(serialized)
            // An existing record is authenticated before overwrite; corruption cannot become new setup.
            if (preferences.contains(RECORD)) read()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, keySource.existingOrCreate())
            cipher.updateAAD(associatedData)
            val payload = serialized.toByteArray(Charsets.UTF_8)
            val ciphertext = try { cipher.doFinal(payload) } finally { payload.fill(0) }
            val envelope = JSONObject().put("version", 1)
                .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP)).toString()
            check(preferences.edit().putString(RECORD, envelope).commit()) { "Vault write did not commit." }
        } catch (failure: PinVaultException) {
            throw failure
        } catch (failure: Exception) {
            throw PinVaultException("Parent credential could not be saved.", failure)
        }
    }

    /** The UI gate must obtain a fresh parent authorization before calling this boundary. */
    @SuppressLint("UseKtx") // KTX edit returns Unit and would lose the checked commit result.
    @Synchronized
    fun clear(parentAuthorized: Boolean) {
        require(parentAuthorized) { "Parent authorization is required to clear the credential." }
        check(preferences.edit().remove(RECORD).commit()) { "Vault removal did not commit." }
    }

    private fun validateMetadata(serialized: String) {
        val metadata = JSONObject(serialized)
        require(!metadata.has("pin") && !metadata.has("plaintextPin")) { "Plaintext PINs are forbidden." }
        require(metadata.length() > 0 && serialized.length <= 16_384) { "Invalid parent metadata." }
    }

    companion object {
        internal const val PREFERENCES = "parent-vault"
        internal const val RECORD = "encrypted-record"
    }
}

internal interface VaultKeySource {
    fun existing(): SecretKey
    fun existingOrCreate(): SecretKey
}

private class AndroidKeyStoreKeySource : VaultKeySource {
    private fun store(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    override fun existing(): SecretKey = checkNotNull(store().getKey(ALIAS, null) as? SecretKey) {
        "Parent credential encryption key is missing."
    }

    override fun existingOrCreate(): SecretKey {
        val existing = store().getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    companion object { private const val ALIAS = "quran-garden-parent-vault-v1" }
}
