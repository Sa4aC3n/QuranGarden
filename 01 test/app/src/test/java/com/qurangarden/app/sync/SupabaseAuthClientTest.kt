package com.qurangarden.app.sync

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SupabaseAuthClientTest {
    private val project = SupabaseProject("https://testproject.supabase.co", "sb_publishable_test_public_key_12345")
    private val userId = "00000000-0000-4000-8000-000000000001"
    private val familyId = "00000000-0000-4000-8000-000000000010"

    @Test fun accountCreationWaitsForEmailConfirmationWithoutInventingASession() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, "{\"id\":\"$userId\",\"email\":\"parent@example.com\"}"))
        assertEquals(SupabaseAuthResult.ConfirmationRequired,
            SupabaseAuthClient(project, http).signUp("parent@example.com", "long-password".toCharArray()))
        assertEquals("/auth/v1/signup", http.path)
        assertNull(http.token)
    }

    @Test fun passwordLoginAndRefreshPreservePermanentOwnerAndRotateTokens() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, sessionJson()))
        val client = SupabaseAuthClient(project, http) { 1_000_000 }
        val result = client.signIn(" parent@example.com ", "long-password".toCharArray()) as SupabaseAuthResult.Session
        assertEquals(userId, result.session.userId)
        assertEquals("/auth/v1/token?grant_type=password", http.path)
        assertEquals("parent@example.com", JSONObject(http.body).getString("email"))
        http.response = SupabaseHttpResponse(200, sessionJson(access = "rotated-access-token-value", refresh = "rotated-refresh-token"))
        val refreshed = client.refresh(result.session)
        assertEquals("rotated-refresh-token", refreshed.refreshToken)
        assertEquals("original-refresh-token", JSONObject(http.body).getString("refresh_token"))
        assertFalse(refreshed.toString().contains(refreshed.accessToken))
        assertFalse(refreshed.toString().contains(refreshed.refreshToken))
    }

    @Test fun unconfirmedEmailDoesNotLookLikeSuccessAndWrongPasswordIsNotHidden() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(400, "{\"error_code\":\"email_not_confirmed\"}"))
        val client = SupabaseAuthClient(project, http)
        assertEquals(SupabaseAuthResult.ConfirmationRequired,
            client.signIn("parent@example.com", "long-password".toCharArray()))
        http.response = SupabaseHttpResponse(400,
            "{\"error_code\":\"invalid_credentials\",\"message\":\"DO_NOT_EXPOSE_PASSWORD\"}")
        try {
            client.signIn("parent@example.com", "long-password".toCharArray()); fail("Invalid login succeeded")
        } catch (failure: SupabaseRequestException) {
            assertEquals("invalid_credentials", failure.code)
            assertFalse(failure.message.orEmpty().contains("DO_NOT_EXPOSE_PASSWORD"))
        }
    }

    @Test fun anonymousSessionAndChangedOwnerDuringRefreshAreRejected() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, sessionJson(anonymous = true)))
        val client = SupabaseAuthClient(project, http) { 1_000_000 }
        try { client.signIn("parent@example.com", "long-password".toCharArray()); fail("Anonymous account accepted") }
        catch (_: IllegalArgumentException) { }
        http.response = SupabaseHttpResponse(200, sessionJson())
        val original = (client.signIn("parent@example.com", "long-password".toCharArray()) as SupabaseAuthResult.Session).session
        http.response = SupabaseHttpResponse(200, sessionJson(owner = "00000000-0000-4000-8000-000000000002"))
        try { client.refresh(original); fail("Owner changed during refresh") } catch (_: IllegalArgumentException) { }
    }

    @Test fun privilegedKeysAndUnsafeEndpointsAreRefusedBeforeAnyRequest() {
        for (key in listOf("sb_secret_private_secret_key_12345", "eyJ.service_role.jwt", "eyJ.anon.jwt")) {
            try { project.copy(publishableKey = key).validate(); fail("Privileged or legacy key accepted") }
            catch (_: IllegalArgumentException) { }
        }
        for (url in listOf("http://testproject.supabase.co", "https://testproject.supabase.co@attacker.example",
            "https://testproject.supabase.co/auth", "https://testproject.supabase.co?key=secret")) {
            try { project.copy(url = url).validate(); fail("Unsafe endpoint accepted") }
            catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun logoutUsesCurrentSessionAndLocalScope() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(204, ""))
        val session = SupabaseSession(userId, "parent@example.com", "original-access-token-value", "refresh-token", 2_000_000)
        SupabaseAuthClient(project, http).signOut(session)
        assertEquals("/auth/v1/logout?scope=local", http.path)
        assertEquals(session.accessToken, http.token)
    }

    @Test fun accountDeletionUsesCurrentSessionAndConfirmedFamilyWithoutAnOwnerParameter() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, "{\"deleted\":true}"))
        val session = SupabaseSession(userId, "parent@example.com", "original-access-token-value", "refresh-token", 2_000_000)
        assertTrue(SupabaseAuthClient(project, http).deleteAccount(session, familyId))
        assertEquals("/rest/v1/rpc/qg_delete_parent_account", http.path)
        assertEquals(session.accessToken, http.token)
        val request = JSONObject(http.body)
        assertEquals(familyId, request.getString("p_family_id"))
        assertEquals(1, request.length())
        assertFalse(request.has("owner_id")); assertFalse(http.body.contains(session.email))
        assertFalse(http.body.contains(session.refreshToken))
    }

    @Test fun invalidFamilyAndDeniedOrUnconfirmedDeletionCannotLookLikeSuccess() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, "{\"deleted\":true}"))
        val session = SupabaseSession(userId, "parent@example.com", "original-access-token-value", "refresh-token", 2_000_000)
        val client = SupabaseAuthClient(project, http)
        try { client.deleteAccount(session, "invalid-family"); fail("Invalid confirmation reached server") }
        catch (_: IllegalArgumentException) { }
        assertEquals("", http.path)
        http.response = SupabaseHttpResponse(403, "{\"code\":\"42501\",\"message\":\"private-account-details\"}")
        try { client.deleteAccount(session, familyId); fail("Denied deletion reported success") }
        catch (failure: SupabaseRequestException) {
            assertEquals(403, failure.status)
            assertFalse(failure.toString().contains("private-account-details"))
        }
        for (body in listOf("{\"deleted\":false}", "{\"deleted\":\"true\"}", "{}", "private-account-response")) {
            http.response = SupabaseHttpResponse(200, body)
            try { client.deleteAccount(session, familyId); fail("Unconfirmed deletion reported success") }
            catch (failure: IllegalStateException) {
                assertNull(failure.cause)
                assertFalse(failure.toString().contains("private-account-response"))
            }
        }
    }

    @Test fun malformedJsonAndUtf8CannotExposeResponsePayloadOrReplaceInvalidBytes() = runTest {
        val secretPayload = "private-access-token-response"
        val client = SupabaseAuthClient(project, FixtureHttp(SupabaseHttpResponse(200, secretPayload)))
        try { client.signIn("parent@example.com", "long-password".toCharArray()); fail("Malformed response accepted") }
        catch (failure: IllegalStateException) {
            assertFalse(failure.toString().contains(secretPayload)); assertNull(failure.cause)
        }
        assertEquals("valid response", decodeSupabaseUtf8("valid response".toByteArray()))
        try { decodeSupabaseUtf8(byteArrayOf(0xC3.toByte(), 0x28)); fail("Invalid UTF-8 was replaced") }
        catch (failure: IllegalStateException) { assertNull(failure.cause) }
    }

    private fun sessionJson(owner: String = userId, access: String = "original-access-token-value",
        refresh: String = "original-refresh-token", anonymous: Boolean = false): String = JSONObject()
        .put("access_token", access).put("refresh_token", refresh).put("token_type", "bearer").put("expires_at", 2_000)
        .put("user", JSONObject().put("id", owner).put("email", "parent@example.com").put("is_anonymous", anonymous)).toString()

    private class FixtureHttp(var response: SupabaseHttpResponse) : SupabaseHttpClient {
        var path = ""; var token: String? = null; var body = ""
        override suspend fun post(project: SupabaseProject, path: String, accessToken: String?,
            body: String, maximumResponseBytes: Int): SupabaseHttpResponse {
            this.path = path; this.token = accessToken; this.body = body
            return response
        }
    }
}
