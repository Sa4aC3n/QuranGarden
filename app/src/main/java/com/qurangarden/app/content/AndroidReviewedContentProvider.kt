package com.qurangarden.app.content

import android.content.res.AssetManager
import com.qurangarden.core.content.*
import com.qurangarden.core.model.AyahKey
import com.qurangarden.core.model.VerificationStatus
import com.qurangarden.core.quran.QuranCatalog
import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** A code-reviewed admission pin, supplied only after offline validation and real human approval. */
@ConsistentCopyVisibility
data class ReviewedLibraryAdmission internal constructor(
    val contentVersion: String,
    val librarySha256: String,
    val evidenceSha256: Map<String, String>,
) {
    init {
        require(contentVersion.isNotBlank() && contentVersion.length <= 120)
        require(hashValue(librarySha256))
        require(evidenceSha256.isNotEmpty() && evidenceSha256.size <= 20_000)
        require(evidenceSha256.all { (path, hash) -> safePath(path) && hashValue(hash) })
    }
}

/** Intentionally absent: no supplied human-reviewed library has been admitted to this application. */
object ReviewedContentRegistration {
    val current: ReviewedLibraryAdmission? = null
}

enum class ReviewedContentUnavailableReason { HUMAN_LIBRARY_NOT_ADMITTED, MISSING_ASSET, INVALID_OR_CHANGED_SOURCE }
sealed interface ReviewedContentLoadResult {
    data class Available(val library: ReviewedContentLibrary) : ReviewedContentLoadResult
    data class Unavailable(val reason: ReviewedContentUnavailableReason) : ReviewedContentLoadResult
}

/**
 * Reads exact admitted offline bytes. An asset's own VERIFIED claims cannot grant admission.
 * Hashes and attestations document an actual supplied review; they cannot prove a person's authority.
 */
class AndroidReviewedContentProvider internal constructor(
    private val openAsset: (String) -> InputStream,
    admission: ReviewedLibraryAdmission? = ReviewedContentRegistration.current,
    private val clock: Clock = Clock.systemUTC(),
) {
    constructor(assets: AssetManager) : this({ path -> assets.open(path) })
    private val admission = admission?.copy(evidenceSha256 = java.util.Collections.unmodifiableMap(
        LinkedHashMap(admission.evidenceSha256)))

    suspend fun load(quran: QuranCatalog): ReviewedContentLoadResult = withContext(Dispatchers.IO) {
        val approved = admission ?: return@withContext ReviewedContentLoadResult.Unavailable(
            ReviewedContentUnavailableReason.HUMAN_LIBRARY_NOT_ADMITTED)
        try {
            val body = read("reviewed/library.json", 8 * 1024 * 1024)
            require(sha256(body) == approved.librarySha256)
            val document = json(body)
            keys(document, setOf("schemaVersion", "contentVersion", "importedAt", "cards"))
            require(number(document, "schemaVersion") == 1 && text(document, "contentVersion") == approved.contentVersion)
            val imported = Instant.parse(text(document, "importedAt"))
            require(imported <= clock.instant())
            val rows = document.getJSONArray("cards")
            require(rows.length() in 1..10_000)
            val evidence = mutableMapOf<String, ByteArray>()
            var evidenceBytes = 0
            fun evidenceFile(path: String, declaredHash: String): ByteArray {
                require(safePath(path) && hashValue(declaredHash) && approved.evidenceSha256[path] == declaredHash)
                return evidence.getOrPut(path) {
                    val bytes = read("reviewed/evidence/$path", 512 * 1024)
                    require(sha256(bytes) == declaredHash)
                    evidenceBytes += bytes.size
                    require(evidenceBytes <= 32 * 1024 * 1024)
                    bytes
                }
            }
            val cards = (0 until rows.length()).map { index ->
                val row = rows.getJSONObject(index)
                keys(row, CARD_KEYS)
                val reviewer = row.getJSONObject("reviewer")
                keys(reviewer, setOf("name", "approvedAt", "documentPath", "documentSha256", "contentSha256"))
                val review = HumanContentReview(text(reviewer, "name"), Instant.parse(text(reviewer, "approvedAt")),
                    text(reviewer, "documentPath"), text(reviewer, "documentSha256"), text(reviewer, "contentSha256"))
                require(review.approvedAt >= Instant.EPOCH && review.approvedAt <= imported)
                val rightsRow = row.getJSONObject("rights")
                keys(rightsRow, setOf("status", "documentPath", "documentSha256", "allowedUses"))
                val rights = ContentDistributionRights(VerificationStatus.valueOf(text(rightsRow, "status")),
                    text(rightsRow, "documentPath"), text(rightsRow, "documentSha256"),
                    strings(rightsRow.getJSONArray("allowedUses")).toSet())
                val contentObject = JSONObject()
                row.keys().asSequence().filter { it != "reviewer" }.forEach { contentObject.put(it, row.get(it)) }
                require(sha256(canonical(contentObject).toByteArray(Charsets.UTF_8)) == review.contentSha256)
                val attestation = json(evidenceFile(review.documentPath, review.documentSha256))
                keys(attestation, setOf("schemaVersion", "decision", "reviewer", "contentSha256", "scopes"))
                val signedIdentity = attestation.getJSONObject("reviewer")
                keys(signedIdentity, setOf("name", "approvedAt"))
                val type = PurposeCardType.valueOf(text(row, "type"))
                val scopes = REVIEW_SCOPES + if (type == PurposeCardType.HADITH) setOf("hadith_authenticity") else emptySet()
                require(number(attestation, "schemaVersion") == 1 && text(attestation, "decision") == "VERIFIED" &&
                    text(attestation, "contentSha256") == review.contentSha256 &&
                    text(signedIdentity, "name") == review.name && text(signedIdentity, "approvedAt") == text(reviewer, "approvedAt") &&
                    strings(attestation.getJSONArray("scopes")).toSet() == scopes)
                evidenceFile(rights.documentPath, rights.documentSha256)
                val references = row.getJSONArray("ayahReferences")
                require(references.length() <= 286)
                val keys = (0 until references.length()).map { position ->
                    val reference = references.getJSONObject(position)
                    keys(reference, setOf("surah", "ayah"))
                    AyahKey(number(reference, "surah"), number(reference, "ayah")).also { require(quran.verse(it) != null) }
                }
                val original = text(row, "originalArabic")
                if (type == PurposeCardType.QURAN) {
                    require(keys.isNotEmpty() && keys == keys.sortedWith(compareBy({ it.surah }, { it.ayah })))
                    require(original == keys.joinToString("\n") { checkNotNull(quran.verse(it)).arabic })
                }
                val card = DailyPurposeCard(text(row, "id"), type, original, nullableText(row, "englishTranslation"),
                    text(row, "sourceName"), text(row, "sourceReference"), nullableText(row, "sourceUrl"),
                    text(row, "childExplanationAr"), text(row, "childExplanationEn"), number(row, "ageBandMin"),
                    number(row, "ageBandMax"), text(row, "practicalActionAr"), text(row, "practicalActionEn"),
                    VerificationStatus.valueOf(text(row, "verificationStatus")), review, rights,
                    text(row, "contentVersion"), strings(row.getJSONArray("uses")).map(ReviewedContentUse::valueOf).toSet(),
                    keys, nullableText(row, "hadithGrade")?.let(HadithGrade::valueOf), nullableText(row, "hadithGradeAuthority"))
                require(card.verificationStatus == VerificationStatus.VERIFIED)
                card
            }
            require(evidence.keys == approved.evidenceSha256.keys)
            ReviewedContentLoadResult.Available(ReviewedContentLibrary(approved.contentVersion, cards))
        } catch (_: FileNotFoundException) {
            ReviewedContentLoadResult.Unavailable(ReviewedContentUnavailableReason.MISSING_ASSET)
        } catch (_: java.io.IOException) {
            ReviewedContentLoadResult.Unavailable(ReviewedContentUnavailableReason.INVALID_OR_CHANGED_SOURCE)
        } catch (_: RuntimeException) {
            ReviewedContentLoadResult.Unavailable(ReviewedContentUnavailableReason.INVALID_OR_CHANGED_SOURCE)
        } catch (_: org.json.JSONException) {
            ReviewedContentLoadResult.Unavailable(ReviewedContentUnavailableReason.INVALID_OR_CHANGED_SOURCE)
        }
    }

    private fun read(path: String, maximum: Int): ByteArray = openAsset(path).use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(total <= maximum - count)
            output.write(buffer, 0, count)
            total += count
        }
        require(total > 0)
        output.toByteArray()
    }

    private fun json(body: ByteArray): JSONObject {
        val source = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString()
        val parser = JSONTokener(source)
        val value = parser.nextValue() as? JSONObject ?: error("Invalid source structure")
        require(parser.nextClean() == '\u0000')
        return value
    }

    private fun keys(value: JSONObject, expected: Set<String>) { require(value.keys().asSequence().toSet() == expected) }
    private fun text(value: JSONObject, field: String) = (value.get(field) as? String ?: error("Invalid source field")).also {
        require(it.length <= 4096 && it.none { character -> character.code < 32 && character !in "\n\r\t" })
    }
    private fun nullableText(value: JSONObject, field: String): String? =
        if (value.get(field) === JSONObject.NULL) null else text(value, field)
    private fun number(value: JSONObject, field: String): Int = when (val input = value.get(field)) {
        is Int -> input
        is Long -> { require(input in Int.MIN_VALUE..Int.MAX_VALUE); input.toInt() }
        else -> error("Invalid source number")
    }
    private fun strings(array: JSONArray): List<String> = (0 until array.length()).map {
        array.get(it) as? String ?: error("Invalid source collection")
    }.also { require(it.size == it.distinct().size) }

    /** Same unescaped Unicode, sorted-key, compact representation as the offline Python importer. */
    internal fun canonical(value: Any): String = when (value) {
        is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{", "}") { key ->
            quote(key) + ":" + canonical(value.get(key)) }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.get(it)) }
        is String -> quote(value)
        is Int, is Long -> value.toString()
        is Boolean -> value.toString()
        JSONObject.NULL -> "null"
        else -> error("Unsupported source value")
    }

    private fun quote(value: String): String = buildString {
        append('"')
        for (character in value) when (character) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000c' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (character.code < 32) append("\\u%04x".format(character.code)) else append(character)
        }
        append('"')
    }

    private companion object {
        val REVIEW_SCOPES = setOf("source", "translation", "child_explanation", "practical_action", "age_band", "rights")
        val CARD_KEYS = setOf("id", "type", "originalArabic", "englishTranslation", "sourceName", "sourceReference",
            "sourceUrl", "childExplanationAr", "childExplanationEn", "ageBandMin", "ageBandMax", "practicalActionAr",
            "practicalActionEn", "verificationStatus", "reviewer", "rights", "contentVersion", "uses", "ayahReferences",
            "hadithGrade", "hadithGradeAuthority")
    }
}

private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { "%02x".format(it.toInt() and 255) }
private fun hashValue(value: String) = value.matches(Regex("[a-f0-9]{64}"))
private fun safePath(value: String) = value.isNotBlank() && value.length <= 512 && !value.startsWith('/') &&
    '\\' !in value && ':' !in value && value.split('/').all { it.isNotBlank() && it != "." && it != ".." }
