package com.qurangarden.app.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SupabaseSessionVaultTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val keys = TestKeys()
    private val project = SupabaseProject("https://testproject.supabase.co", "sb_publishable_test_public_key_12345")
    private val session = SupabaseSession("00000000-0000-4000-8000-000000000001", "parent@example.com",
        "private-access-token-value", "private-refresh-token-value", 2_000_000)
    private val preferences get() = context.getSharedPreferences(SupabaseSessionVault.PREFERENCES, Context.MODE_PRIVATE)

    @Before fun resetPreferences() { assertTrue(preferences.edit().clear().commit()) }

    @Test fun disabledByDefaultAndRequiresBothParentAuthorizationAndExplicitConsent() {
        val vault = SupabaseSessionVault(context, keys)
        assertFalse(vault.isEnabled()); assertNull(vault.read())
        for ((parent, consent) in listOf(false to true, true to false, false to false)) {
            try { vault.configure(project, session, parent, consent); fail("Consent bypassed") }
            catch (_: IllegalArgumentException) { }
            assertFalse(vault.isEnabled())
        }
    }

    @Test fun tokensAndEmailAreEncryptedAndRecoverableAfterVaultRecreation() {
        SupabaseSessionVault(context, keys).configure(project, session, true, true)
        val raw = preferences.all.toString()
        assertFalse(raw.contains(session.accessToken)); assertFalse(raw.contains(session.refreshToken))
        assertFalse(raw.contains(session.email))
        assertEquals(SupabaseCloudCredentials(project, session), SupabaseSessionVault(context, keys).read())
    }

    @Test fun ciphertextDamageAndMissingKeysFailWithoutReplacingData() {
        val vault = SupabaseSessionVault(context, keys)
        vault.configure(project, session, true, true)
        val original = preferences.getString(SupabaseSessionVault.RECORD, null)!!
        val envelope = JSONObject(original).put("ciphertext", "AAAA".repeat(32)).toString()
        assertTrue(preferences.edit().putString(SupabaseSessionVault.RECORD, envelope).commit())
        try { vault.read(); fail("Tampered record decrypted") } catch (_: IllegalStateException) { }
        try { vault.configure(project, session, true, true); fail("Tampered record overwritten") } catch (_: IllegalStateException) { }
        assertEquals(envelope, preferences.getString(SupabaseSessionVault.RECORD, null))
        assertTrue(preferences.edit().putString(SupabaseSessionVault.RECORD, original).commit())
        keys.delete()
        try { vault.read(); fail("Missing key silently recreated") } catch (_: IllegalStateException) { }
    }

    @Test fun rotationPersistsNewTokenButCannotReassignOwnerOrUseChangedConsent() {
        val vault = SupabaseSessionVault(context, keys)
        vault.configure(project, session, true, true)
        val expected = vault.read()!!
        val rotated = session.copy(accessToken = "new-private-access-token-value", refreshToken = "new-refresh-token-value")
        vault.replaceSession(expected, rotated, true)
        assertEquals(rotated, SupabaseSessionVault(context, keys).read()!!.session)
        try { vault.replaceSession(expected, session, true); fail("Stale refresh overwrote rotation") } catch (_: IllegalStateException) { }
        try {
            vault.replaceSession(vault.read()!!, rotated.copy(userId = "00000000-0000-4000-8000-000000000002"), true)
            fail("Owner changed")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun successfulReceiptRequiresUnchangedConsentAndRevocationRemovesTokens() {
        val vault = SupabaseSessionVault(context, keys)
        vault.configure(project, session, true, true)
        val expected = vault.read()!!
        val receipt = CloudSyncReceipt(1000, "\"2\"")
        vault.markSuccessful(expected, receipt)
        assertEquals(receipt, vault.receipt())
        try { vault.revoke(false); fail("Parent authorization bypassed") } catch (_: IllegalArgumentException) { }
        vault.revoke(true)
        assertFalse(vault.isEnabled()); assertNull(vault.read()); assertNull(vault.receipt()); assertNull(keys.existing())
        try { vault.markSuccessful(expected, receipt); fail("Revoked sync reported success") } catch (_: IllegalStateException) { }
    }

    private class TestKeys : SupabaseVaultKeys {
        private var key: SecretKey? = null
        override fun existing() = key
        override fun existingOrCreate(): SecretKey = key ?: SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES").also { key = it }
        override fun delete() { key = null }
    }
}
