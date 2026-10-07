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

    @Test fun authorizationLostDuringEncryptionCannotSaveTokensOrEnableConsent() {
        val vault = SupabaseSessionVault(context, keys)
        var authorized = true
        keys.onEncrypt = { authorized = false }
        try {
            vault.configure(project, session, parentAuthorized = true, consent = true,
                guard = { check(authorized) { "Parent operation expired." } })
            fail("A stale Boolean authorized the post-encryption commit")
        } catch (_: IllegalStateException) { }
        assertFalse(vault.isEnabled())
        assertNull(vault.read())
        assertFalse(preferences.contains(SupabaseSessionVault.RECORD))
    }

    @Test fun finalOperationGuardProtectsRefreshReceiptsAndRevocation() {
        val vault = SupabaseSessionVault(context, keys)
        vault.configure(project, session, true, true)
        val expected = vault.read()!!
        val original = preferences.all.toMap()
        val rotated = session.copy(accessToken = "new-private-access-token-value", refreshToken = "new-refresh-token-value")
        fun expireBeforeCommit(mutation: (() -> Unit) -> Unit) {
            var checks = 0
            try {
                mutation { check(++checks == 1) { "Parent operation epoch changed." } }
                fail("Expired operation committed private storage")
            } catch (_: IllegalStateException) { }
            assertEquals(2, checks)
            assertEquals(original, preferences.all)
            assertEquals(expected, vault.read())
            assertNotNull(keys.existing())
        }
        expireBeforeCommit { guard -> vault.replaceSession(expected, rotated, true, guard = guard) }
        expireBeforeCommit { guard -> vault.markSuccessful(expected, CloudSyncReceipt(1000, "\"2\""), guard = guard) }
        expireBeforeCommit { guard -> vault.revoke(true, guard = guard) }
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

    @Test fun malformedStoredRecordCannotLeakPrivateMaterialThroughExceptionCauses() {
        val vault = SupabaseSessionVault(context, keys)
        vault.configure(project, session, true, true)
        val malformed = "private-refresh-token-value invalid JSON private-access-token-value"
        assertTrue(preferences.edit().putString(SupabaseSessionVault.RECORD, malformed).commit())
        try { vault.read(); fail("Malformed record accepted") }
        catch (failure: IllegalStateException) {
            assertNull(failure.cause)
            assertFalse(failure.toString().contains(session.accessToken))
            assertFalse(failure.toString().contains(session.refreshToken))
        }
        assertEquals(malformed, preferences.getString(SupabaseSessionVault.RECORD, null))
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
        var onEncrypt: () -> Unit = {}
        override fun existing() = key
        override fun existingOrCreate(): SecretKey {
            onEncrypt()
            return key ?: SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES").also { key = it }
        }
        override fun delete() { key = null }
    }
}
