package com.qurangarden.app.sync

import com.qurangarden.core.sync.EncryptedFamilyBackup
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One permanent parent account owns one encrypted family snapshot, enforced by server-side CAS. */
class EncryptedSupabaseCloudTransport(private val project: SupabaseProject, private val session: SupabaseSession,
    private val familyId: String, private val http: SupabaseHttpClient = SupabaseHttpsClient) : EncryptedCloudTransport {
    init { project.validate(); session.validate(); require(UUID.fromString(familyId).toString() == familyId) }

    /** Metadata is available to the owner before explicit adoption of a family on a new device. */
    suspend fun peekRemoteFamily(): String? = withContext(Dispatchers.IO) {
        val response = http.post(project, "/rest/v1/rpc/qg_remote_family", session.accessToken, "{}", 4096)
        requireSupabaseSuccess(response)
        if (response.body.trim() == "null") null
        else supabaseJsonContract { JSONObject(response.body).getString("family_id").also(::validateFamily) }
    }

    override suspend fun fetch(): EncryptedRemoteSnapshot? = withContext(Dispatchers.IO) {
        val value = read() ?: return@withContext null
        require(value.getString("family_id") == familyId) { "Remote backup belongs to a different family." }
        supabaseJsonContract {
            val revision = value.getString("revision").also(::validateDecimalRevision)
            EncryptedRemoteSnapshot("\"$revision\"", decodePayload(value.getString("payload")))
        }
    }

    override suspend fun put(bytes: ByteArray, expectedRevision: String?): CloudPutResult = withContext(Dispatchers.IO) {
        require(bytes.size in 64..EncryptedFamilyBackup.MAX_FILE_BYTES)
        val expected = expectedRevision?.let {
            require(it.matches(Regex("\"[1-9][0-9]{0,18}\""))) { "Invalid cloud revision." }
            it.substring(1, it.length - 1).also(::validateDecimalRevision)
        }
        val payload = JSONObject().put("p_family_id", familyId).put("p_payload", encodePayload(bytes))
            .put("p_expected_revision", expected ?: JSONObject.NULL)
        val response = http.post(project, "/rest/v1/rpc/qg_put_snapshot", session.accessToken, payload.toString(), 4096)
        requireSupabaseSuccess(response)
        supabaseJsonContract {
            val result = JSONObject(response.body)
            when (result.getString("status")) {
                "written" -> CloudPutResult.Written("\"${result.getString("revision").also(::validateDecimalRevision)}\"")
                "conflict" -> CloudPutResult.Conflict
                "family_mismatch" -> throw IllegalStateException("Cloud account belongs to a different family.")
                else -> throw IllegalStateException("Cloud returned an unknown write result.")
            }
        }
    }

    private suspend fun read(): JSONObject? {
        val response = http.post(project, "/rest/v1/rpc/qg_read_snapshot", session.accessToken, "{}",
            EncryptedFamilyBackup.MAX_FILE_BYTES * 2 + 4096)
        requireSupabaseSuccess(response)
        if (response.body.trim() == "null") return null
        return supabaseJsonContract { JSONObject(response.body).also { validateFamily(it.getString("family_id")) } }
    }

    private fun validateFamily(value: String) { require(UUID.fromString(value).toString() == value) }
    private fun validateDecimalRevision(value: String) {
        require(value.matches(Regex("[1-9][0-9]{0,18}")) && value.toLongOrNull() != null) { "Invalid cloud revision." }
    }

    private fun encodePayload(bytes: ByteArray): String = buildString(2 + bytes.size * 2) {
        append("\\x")
        for (byte in bytes) { val value = byte.toInt() and 255; append(HEX[value ushr 4]); append(HEX[value and 15]) }
    }
    private fun decodePayload(value: String): ByteArray {
        require(value.startsWith("\\x") && value.length % 2 == 0 &&
            (value.length - 2) / 2 in 64..EncryptedFamilyBackup.MAX_FILE_BYTES) { "Invalid cloud backup payload." }
        return ByteArray((value.length - 2) / 2) { index ->
            val first = value[index * 2 + 2].digitToIntOrNull(16)
            val second = value[index * 2 + 3].digitToIntOrNull(16)
            require(first != null && second != null) { "Invalid cloud backup encoding." }
            ((first shl 4) or second).toByte()
        }
    }
    companion object { private const val HEX = "0123456789abcdef" }
}
