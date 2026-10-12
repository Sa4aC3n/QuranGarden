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
class SupabaseCloudTransportTest {
    private val family = "00000000-0000-4000-8000-000000000010"
    private val other = "00000000-0000-4000-8000-000000000020"
    private val project = SupabaseProject("https://testproject.supabase.co", "sb_publishable_test_public_key_12345")
    private val session = SupabaseSession("00000000-0000-4000-8000-000000000001", "parent@example.com",
        "owner-access-token-value", "refresh-token", 2_000_000)

    @Test fun encryptedPayloadAndRevisionRoundTripWithoutOwnerParameter() = runTest {
        val bytes = ByteArray(128) { it.toByte() }
        val http = FixtureHttp(SupabaseHttpResponse(200, "{\"status\":\"written\",\"revision\":\"1\"}"))
        val transport = EncryptedSupabaseCloudTransport(project, session, family, http)
        assertEquals(CloudPutResult.Written("\"1\""), transport.put(bytes, null))
        val request = JSONObject(http.body)
        assertTrue(request.isNull("p_expected_revision"))
        assertFalse(request.has("owner_id"))
        assertEquals(session.accessToken, http.token)
        http.response = SupabaseHttpResponse(200, JSONObject().put("family_id", family).put("revision", "1")
            .put("payload", request.getString("p_payload")).toString())
        assertArrayEquals(bytes, transport.fetch()!!.bytes)
    }

    @Test fun conflictIsVisibleAndUsesTheExactExpectedRevision() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, "{\"status\":\"conflict\"}"))
        assertEquals(CloudPutResult.Conflict,
            EncryptedSupabaseCloudTransport(project, session, family, http).put(ByteArray(64), "\"47\""))
        assertEquals("47", JSONObject(http.body).getString("p_expected_revision"))
    }

    @Test fun remoteFamilyMetadataCanBeInspectedButForeignSnapshotIsNotFetchedAsLocal() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, JSONObject().put("family_id", other).put("revision", "1")
            .put("payload", "\\x" + "00".repeat(64)).toString()))
        val transport = EncryptedSupabaseCloudTransport(project, session, family, http)
        assertEquals(other, transport.peekRemoteFamily())
        try { transport.fetch(); fail("Foreign family fetched as local") } catch (_: IllegalArgumentException) { }
    }

    @Test fun absentBackupIsDistinctFromAuthorizationFailureAndMalformedPayload() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, "null"))
        val transport = EncryptedSupabaseCloudTransport(project, session, family, http)
        assertNull(transport.fetch())
        http.response = SupabaseHttpResponse(403, "{\"code\":\"42501\"}")
        try { transport.fetch(); fail("Denied request treated as missing") } catch (_: SupabaseRequestException) { }
        http.response = SupabaseHttpResponse(200, JSONObject().put("family_id", family).put("revision", "1")
            .put("payload", "\\x" + "zz".repeat(64)).toString())
        try { transport.fetch(); fail("Malformed backup accepted") } catch (_: IllegalArgumentException) { }
    }

    @Test fun invalidRevisionAndShortPayloadCannotReachServer() = runTest {
        val http = FixtureHttp(SupabaseHttpResponse(200, "{}"))
        val transport = EncryptedSupabaseCloudTransport(project, session, family, http)
        for (revision in listOf("1", "\"0\"", "\"9223372036854775808\"", "\"1\"\r\nInjected: value")) {
            try { transport.put(ByteArray(64), revision); fail("Invalid revision accepted") } catch (_: IllegalArgumentException) { }
        }
        try { transport.put(ByteArray(63), null); fail("Short payload accepted") } catch (_: IllegalArgumentException) { }
        assertEquals(0, http.calls)
    }

    private class FixtureHttp(var response: SupabaseHttpResponse) : SupabaseHttpClient {
        var calls = 0; var body = ""; var token: String? = null
        override suspend fun post(project: SupabaseProject, path: String, accessToken: String?, body: String,
            maximumResponseBytes: Int): SupabaseHttpResponse {
            calls++; this.body = body; this.token = accessToken; return response
        }
    }
}
