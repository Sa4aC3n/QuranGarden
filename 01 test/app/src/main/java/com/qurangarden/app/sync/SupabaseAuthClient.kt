package com.qurangarden.app.sync

import java.net.HttpURLConnection
import java.net.URI
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONException

/** Only a public application key belongs on an Android device. No legacy or privileged keys. */
data class SupabaseProject(val url: String, val publishableKey: String) {
    fun validate(): SupabaseProject = apply {
        val uri = URI(url)
        require(url.length <= 2048 && uri.scheme == "https" &&
            uri.host?.matches(Regex("[a-z0-9-]+\\.supabase\\.co")) == true &&
            uri.userInfo == null && uri.query == null && uri.fragment == null &&
            uri.port == -1 && (uri.path.isNullOrEmpty() || uri.path == "/")) {
            "Use the HTTPS project URL supplied by Supabase."
        }
        require(publishableKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]{12,512}"))) {
            "A Supabase publishable key is required; secret and service-role keys are refused."
        }
    }

    override fun toString(): String = "SupabaseProject(url=$url, publishableKey=<public key>)"
}

data class SupabaseSession(val userId: String, val email: String, val accessToken: String,
    val refreshToken: String, val expiresAtMillis: Long) {
    fun validate(): SupabaseSession = apply {
        require(UUID.fromString(userId).toString() == userId)
        require(validSupabaseEmail(email))
        require(accessToken.length in 16..16_384 && accessToken.all { it.code in 33..126 })
        require(refreshToken.length in 8..4096 && refreshToken.all { it.code in 33..126 })
        require(expiresAtMillis > 0)
    }

    fun needsRefresh(nowMillis: Long = System.currentTimeMillis()): Boolean = expiresAtMillis <= nowMillis + 60_000
    override fun toString(): String = "SupabaseSession(userId=$userId, tokens=<redacted>)"
}

sealed interface SupabaseAuthResult {
    data class Session(val session: SupabaseSession) : SupabaseAuthResult
    data object ConfirmationRequired : SupabaseAuthResult
}

/** Exceptions never contain a server response, email, password or token. */
class SupabaseRequestException(val status: Int, val code: String?) : IllegalStateException(
    when (status) {
        401, 403 -> "Cloud sign-in or authorization was refused."
        429 -> "Too many cloud requests. Try again later."
        in 300..399 -> "Cloud redirects are refused."
        else -> "The cloud request failed."
    })

data class SupabaseHttpResponse(val status: Int, val body: String) {
    override fun toString(): String = "SupabaseHttpResponse(status=$status, body=<redacted>)"
}
fun interface SupabaseHttpClient {
    suspend fun post(project: SupabaseProject, path: String, accessToken: String?,
        body: String, maximumResponseBytes: Int): SupabaseHttpResponse
}

/** REST endpoints and response fields follow the official Supabase Auth OpenAPI contract. */
class SupabaseAuthClient(private val project: SupabaseProject,
    private val http: SupabaseHttpClient = SupabaseHttpsClient,
    private val nowMillis: () -> Long = System::currentTimeMillis) {
    init { project.validate() }

    suspend fun signUp(email: String, password: CharArray): SupabaseAuthResult {
        val value = auth("/auth/v1/signup", email, password)
        return if (!value.isNull("access_token") && value.optString("access_token").isNotEmpty()) SupabaseAuthResult.Session(session(value))
        else SupabaseAuthResult.ConfirmationRequired
    }

    suspend fun signIn(email: String, password: CharArray): SupabaseAuthResult = try {
        SupabaseAuthResult.Session(session(auth("/auth/v1/token?grant_type=password", email, password)))
    } catch (failure: SupabaseRequestException) {
        if (failure.code == "email_not_confirmed") SupabaseAuthResult.ConfirmationRequired else throw failure
    }

    suspend fun refresh(currentSession: SupabaseSession): SupabaseSession {
        currentSession.validate()
        val value = request("/auth/v1/token?grant_type=refresh_token", null,
            JSONObject().put("refresh_token", currentSession.refreshToken))
        return session(value).also { require(it.userId == currentSession.userId) { "Cloud account changed during refresh." } }
    }

    /** Device-local logout; other devices keep their sessions. Local consent must also be revoked. */
    suspend fun signOut(session: SupabaseSession) {
        session.validate()
        val response = http.post(project, "/auth/v1/logout?scope=local", session.accessToken, "{}", MAX_AUTH_BYTES)
        requireSupabaseSuccess(response)
    }

    /** Explicit parent confirmation belongs to the caller; server ownership is never client input. */
    suspend fun deleteAccount(session: SupabaseSession, familyId: String): Boolean {
        session.validate()
        require(UUID.fromString(familyId).toString() == familyId) { "A canonical family UUID is required." }
        val response = http.post(project, "/rest/v1/rpc/qg_delete_parent_account", session.accessToken,
            JSONObject().put("p_family_id", familyId).toString(), MAX_AUTH_BYTES)
        requireSupabaseSuccess(response)
        return supabaseJsonContract {
            check(JSONObject(response.body).get("deleted") == true) { "Cloud account deletion was not confirmed." }
            true
        }
    }

    private suspend fun auth(path: String, email: String, password: CharArray): JSONObject {
        val normalizedEmail = email.trim()
        require(validSupabaseEmail(normalizedEmail)) { "Enter a valid parent email address." }
        require(password.size in 8..256 && password.any { !it.isWhitespace() }) {
            "Use an account password of 8 to 256 characters."
        }
        return request(path, null, JSONObject().put("email", normalizedEmail).put("password", String(password)))
    }

    private suspend fun request(path: String, token: String?, payload: JSONObject): JSONObject {
        val response = http.post(project, path, token, payload.toString(), MAX_AUTH_BYTES)
        requireSupabaseSuccess(response)
        return supabaseJsonContract { JSONObject(response.body) }
    }

    private fun session(value: JSONObject): SupabaseSession = supabaseJsonContract {
        val user = value.getJSONObject("user")
        require(!user.optBoolean("is_anonymous", false)) { "A permanent parent account is required." }
        require(value.getString("token_type").equals("bearer", ignoreCase = true))
        val expirySeconds = if (value.has("expires_at")) value.getLong("expires_at")
            else Math.addExact(nowMillis() / 1000, value.getLong("expires_in"))
        SupabaseSession(user.getString("id"), user.getString("email"), value.getString("access_token"),
            value.getString("refresh_token"), Math.multiplyExact(expirySeconds, 1000)).validate().also {
            require(it.expiresAtMillis > nowMillis()) { "Cloud session has already expired." }
        }
    }

    companion object { private const val MAX_AUTH_BYTES = 65_536 }
}

internal fun validSupabaseEmail(value: String): Boolean = value.length in 3..254 &&
    value.all { it.code in 33..126 } && value.matches(Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))

internal inline fun <T> supabaseJsonContract(block: () -> T): T = try { block() }
catch (_: JSONException) { throw IllegalStateException("Cloud returned an invalid JSON response.") }

internal fun decodeSupabaseUtf8(bytes: ByteArray): String = try {
    Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
} catch (_: java.nio.charset.CharacterCodingException) {
    throw IllegalStateException("Cloud returned invalid UTF-8 data.")
}

internal fun requireSupabaseSuccess(response: SupabaseHttpResponse) {
    if (response.status in 200..299) return
    val code = runCatching { JSONObject(response.body).let { it.optString("error_code").ifEmpty { it.optString("code") } } }.getOrNull()
        ?.takeIf { it.matches(Regex("[A-Za-z0-9_]{1,80}")) }
    throw SupabaseRequestException(response.status, code)
}

/** HTTPS with bounded bodies, explicit user JWT and no redirect forwarding of credentials. */
object SupabaseHttpsClient : SupabaseHttpClient {
    override suspend fun post(project: SupabaseProject, path: String, accessToken: String?, body: String,
        maximumResponseBytes: Int): SupabaseHttpResponse = withContext(Dispatchers.IO) {
        project.validate()
        require(path.startsWith("/auth/v1/") || path.startsWith("/rest/v1/rpc/qg_"))
        require(!path.contains('#') && !path.contains('\\') && !path.contains(".."))
        val connection = URI(project.url.trimEnd('/') + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"; connection.instanceFollowRedirects = false
            connection.useCaches = false; connection.connectTimeout = 12_000; connection.readTimeout = 30_000
            connection.setRequestProperty("apikey", project.publishableKey)
            if (accessToken != null) {
                require(accessToken.length in 16..16_384 && accessToken.all { it.code in 33..126 })
                connection.setRequestProperty("Authorization", "Bearer $accessToken")
            }
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val payload = body.toByteArray(Charsets.UTF_8)
            try {
                connection.doOutput = true; connection.setFixedLengthStreamingMode(payload.size)
                connection.outputStream.use { it.write(payload) }
            } finally { payload.fill(0) }
            val status = connection.responseCode
            val length = connection.contentLengthLong
            require(length == -1L || length in 0..maximumResponseBytes.toLong()) { "Cloud response exceeds its size limit." }
            if (status != 204 && length != 0L) {
                check(connection.contentType?.substringBefore(';')?.trim()?.equals("application/json", true) == true) {
                    "Cloud returned an unexpected content type."
                }
            }
            val input = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = input?.use { stream ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val size = stream.read(buffer)
                    if (size == -1) break
                    require(output.size() <= maximumResponseBytes - size) { "Cloud response exceeds its size limit." }
                    output.write(buffer, 0, size)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            try { SupabaseHttpResponse(status, decodeSupabaseUtf8(bytes)) } finally { bytes.fill(0) }
        } catch (_: IOException) {
            // Network exception text is not copied into UI/loggable errors or retained as a cause.
            throw SupabaseRequestException(-1, "network_error")
        } finally { connection.disconnect() }
    }
}
