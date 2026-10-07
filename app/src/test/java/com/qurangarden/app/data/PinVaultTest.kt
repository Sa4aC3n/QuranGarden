package com.qurangarden.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Uses actual AES/GCM; hardware-backed AndroidKeyStore enrollment remains a device check. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PinVaultTest {
    private lateinit var context: Context
    private lateinit var keys: VaultKeySource
    private val metadata = JSONObject().put("saltBase64", "test-salt")
        .put("hashBase64", "test-hash").put("iterations", 120_000)
        .put("failedAttempts", 4).put("lockedUntilMillis", 1_800_000_000_000L).toString()

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(PinVault.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        keys = object : VaultKeySource {
            override fun existing(): SecretKey = key
            override fun existingOrCreate(): SecretKey = key
        }
    }

    @Test fun encryptedMetadataAndThrottleSurviveANewVaultInstance() {
        assertNull(PinVault(context, keys).read())
        PinVault(context, keys).write(metadata)
        assertEquals(metadata, PinVault(context, keys).read())
        val stored = context.getSharedPreferences(PinVault.PREFERENCES, Context.MODE_PRIVATE)
            .getString(PinVault.RECORD, null)!!
        assertFalse(stored.contains("test-salt"))
        assertFalse(stored.contains("test-hash"))
        assertFalse(stored.contains("failedAttempts"))
        assertFalse(stored.contains("1800000000000"))
    }

    @Test fun corruptedCiphertextFailsClosedAndCannotBeSilentlyOverwritten() {
        val vault = PinVault(context, keys)
        vault.write(metadata)
        val prefs = context.getSharedPreferences(PinVault.PREFERENCES, Context.MODE_PRIVATE)
        val envelope = JSONObject(prefs.getString(PinVault.RECORD, null)!!)
        val original = envelope.getString("ciphertext")
        val changed = (if (original.first() == 'A') "B" else "A") + original.drop(1)
        prefs.edit().putString(PinVault.RECORD, envelope.put("ciphertext", changed).toString()).commit()
        expectVaultFailure { vault.read() }
        expectVaultFailure { vault.write(metadata) }
        assertTrue(prefs.contains(PinVault.RECORD))
    }

    @Test fun missingKeystoreKeyFailsClosedWithoutCreatingAReplacement() {
        PinVault(context, keys).write(metadata)
        val unavailable = object : VaultKeySource {
            override fun existing(): SecretKey = error("Key missing")
            override fun existingOrCreate(): SecretKey = error("Replacement must not be requested")
        }
        expectVaultFailure { PinVault(context, unavailable).read() }
        expectVaultFailure { PinVault(context, unavailable).write(metadata) }
    }

    @Test fun explicitAuthorizationIsRequiredToClearMetadata() {
        val vault = PinVault(context, keys)
        vault.write(metadata)
        try {
            vault.clear(false)
            fail("Unauthorized clear must fail")
        } catch (expected: IllegalArgumentException) {
            assertNotNull(vault.read())
        }
        vault.clear(true)
        assertNull(vault.read())
    }

    @Test fun plaintextPinFieldIsRejectedBeforeStorage() {
        expectVaultFailure { PinVault(context, keys).write("{\"pin\":\"1234\"}") }
        assertNull(PinVault(context, keys).read())
    }

    private fun expectVaultFailure(operation: () -> Any?) {
        try {
            operation()
            fail("Expected fail-closed parent vault")
        } catch (expected: PinVaultException) {
            assertNotNull(expected.message)
        }
    }
}
