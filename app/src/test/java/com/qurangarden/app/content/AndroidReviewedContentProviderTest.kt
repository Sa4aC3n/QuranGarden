package com.qurangarden.app.content

import com.qurangarden.app.quran.AndroidQuranProvider
import com.qurangarden.app.quran.QuranLoadResult
import com.qurangarden.core.content.ReviewedContentUse
import com.qurangarden.core.model.AgeBand
import com.qurangarden.core.model.AppLanguage
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidReviewedContentProviderTest {
    /** Independently encoded Python fixtures contain secular text, not religious app payloads. */
    private class Fixture {
        val quran = runBlocking {
            (AndroidQuranProvider(RuntimeEnvironment.getApplication().assets).load() as QuranLoadResult.Available).catalog
        }
        val assets = mutableMapOf("reviewed/library.json" to resource("library.json"),
            "reviewed/evidence/fixtures/review.json" to resource("review.json"),
            "reviewed/evidence/fixtures/rights.txt" to resource("rights.txt"))
        val receipt = JSONObject(resource("fixture-receipt.json").toString(Charsets.UTF_8))
        val hashes = receipt.getJSONObject("evidenceSha256").let { values ->
            values.keys().asSequence().associateWith { values.getString(it) }.toMutableMap()
        }
        var reads = 0
        val clock = Clock.fixed(Instant.parse("2026-10-13T00:00:00Z"), ZoneOffset.UTC)
        fun admission() = ReviewedLibraryAdmission("secular-fixture-v1", receipt.getString("librarySha256"), hashes)
        fun provider(approved: ReviewedLibraryAdmission? = admission()) = AndroidReviewedContentProvider({ path ->
            reads++
            ByteArrayInputStream(assets[path] ?: throw FileNotFoundException(path))
        }, approved, clock)
        fun repinLibrary(body: ByteArray) {
            assets["reviewed/library.json"] = body
            receipt.put("librarySha256", hash(body))
        }
        /** Negative cases reseal only this synthetic test declaration to exercise deeper validation. */
        fun mutateAndResealFixture(change: (JSONObject) -> Unit) {
            val library = JSONObject(assets.getValue("reviewed/library.json").toString(Charsets.UTF_8))
            val card = library.getJSONArray("cards").getJSONObject(0)
            change(card)
            val unsigned = JSONObject()
            card.keys().asSequence().filter { it != "reviewer" }.forEach { unsigned.put(it, card.get(it)) }
            val digest = hash(provider().canonical(unsigned).toByteArray(Charsets.UTF_8))
            val review = JSONObject(assets.getValue("reviewed/evidence/fixtures/review.json").toString(Charsets.UTF_8))
                .put("contentSha256", digest)
            val body = review.toString().toByteArray(Charsets.UTF_8)
            val reviewHash = hash(body)
            assets["reviewed/evidence/fixtures/review.json"] = body
            hashes["fixtures/review.json"] = reviewHash
            card.getJSONObject("reviewer").put("contentSha256", digest).put("documentSha256", reviewHash)
            repinLibrary(library.toString().toByteArray(Charsets.UTF_8))
        }
        fun hash(body: ByteArray) = MessageDigest.getInstance("SHA-256").digest(body)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        private fun resource(name: String) = checkNotNull(javaClass.classLoader.getResourceAsStream("reviewed/$name"))
            .use { it.readBytes() }
    }

    @Test fun noAdmissionCannotBeGrantedByAssetsDeclaringVerified() = runBlocking {
        val fixture = Fixture()
        assertNull(ReviewedContentRegistration.current)
        assertEquals(ReviewedContentLoadResult.Unavailable(ReviewedContentUnavailableReason.HUMAN_LIBRARY_NOT_ADMITTED),
            fixture.provider(null).load(fixture.quran))
        assertEquals(0, fixture.reads)
    }

    @Test fun independentlySealedSourcePreservesExactCopyAndSupportsEveryUse() = runBlocking {
        val fixture = Fixture()
        val result = fixture.provider().load(fixture.quran) as ReviewedContentLoadResult.Available
        assertEquals(1, result.library.cards.size)
        assertEquals("Secular fixture العربية <tag>/ café 🎋", result.library.cards.single().childExplanationAr)
        assertEquals("Secular fixture EN exact text.\n", result.library.cards.single().childExplanationEn)
        assertEquals(fixture.receipt.getString("cardContentSha256"), result.library.cards.single().reviewer!!.contentSha256)
        ReviewedContentUse.entries.forEach { use ->
            assertEquals(1, result.library.query(use, AgeBand.AGES_4_TO_6, AppLanguage.ARABIC).size)
        }
        assertFalse(result.library.meets365CardTarget)
    }

    @Test fun changedLibraryBytesAreRejectedBeforeClaimedReviewIsRead() = runBlocking {
        val fixture = Fixture()
        fixture.assets["reviewed/library.json"] = fixture.assets.getValue("reviewed/library.json") + byteArrayOf(32)
        assertEquals(unavailable(), fixture.provider().load(fixture.quran))
        assertEquals(1, fixture.reads)
    }

    @Test fun libraryPinAloneDoesNotReplaceTheExistingPayloadBoundReview() = runBlocking {
        val fixture = Fixture()
        val library = JSONObject(fixture.assets.getValue("reviewed/library.json").toString(Charsets.UTF_8))
        library.getJSONArray("cards").getJSONObject(0).put("childExplanationEn", "ALTERED SECULAR FIXTURE")
        fixture.repinLibrary(library.toString().toByteArray(Charsets.UTF_8))
        assertEquals(unavailable(), fixture.provider().load(fixture.quran))
    }

    @Test fun syntheticallySealedQuranClaimsCannotReplaceTheCanonicalOriginal() = runBlocking {
        val fixture = Fixture()
        fixture.mutateAndResealFixture { it.put("type", "QURAN") }
        assertEquals(unavailable(), fixture.provider().load(fixture.quran))
    }

    @Test fun syntheticallySealedReferencesStillRequireARealCanonicalAyah() = runBlocking {
        val fixture = Fixture()
        fixture.mutateAndResealFixture { it.getJSONArray("ayahReferences").getJSONObject(0).put("ayah", 999) }
        assertEquals(unavailable(), fixture.provider().load(fixture.quran))
    }

    @Test fun exactPinCannotTurnMalformedUtf8OrUnapprovedStatusIntoAvailableRecords() = runBlocking {
        val malformed = Fixture()
        malformed.repinLibrary(byteArrayOf(0xc3.toByte(), 0x28))
        assertEquals(unavailable(), malformed.provider().load(malformed.quran))
        val pending = Fixture()
        pending.mutateAndResealFixture { it.put("verificationStatus", "PENDING_REVIEW") }
        assertEquals(unavailable(), pending.provider().load(pending.quran))
    }

    @Test fun changedRightsEvidenceAndMissingAttestationStayUnavailable() = runBlocking {
        val fixture = Fixture()
        fixture.assets["reviewed/evidence/fixtures/rights.txt"] = "ALTERED SECULAR FIXTURE".toByteArray()
        assertEquals(unavailable(), fixture.provider().load(fixture.quran))
        fixture.assets.remove("reviewed/evidence/fixtures/review.json")
        assertEquals(ReviewedContentLoadResult.Unavailable(ReviewedContentUnavailableReason.MISSING_ASSET),
            fixture.provider().load(fixture.quran))
    }

    @Test fun unrelatedEvidenceAndMismatchedRegisteredVersionCannotGrantAdmission() = runBlocking {
        val fixture = Fixture()
        assertEquals(unavailable(), fixture.provider(fixture.admission().copy(contentVersion = "different-fixture"))
            .load(fixture.quran))
        val extra = fixture.admission().copy(evidenceSha256 = fixture.hashes + ("fixtures/extra.txt" to "0".repeat(64)))
        assertEquals(unavailable(), fixture.provider(extra).load(fixture.quran))
    }

    @Test fun admissionEvidenceIsCopiedAndCannotBeChangedAfterProviderConstruction() = runBlocking {
        val fixture = Fixture()
        val provider = fixture.provider()
        fixture.hashes["fixtures/review.json"] = "0".repeat(64)
        assertTrue(provider.load(fixture.quran) is ReviewedContentLoadResult.Available)
    }

    @Test fun futureImportAndApprovalCannotBecomeCurrentData() = runBlocking {
        val fixture = Fixture()
        val provider = AndroidReviewedContentProvider({ path -> ByteArrayInputStream(fixture.assets.getValue(path)) },
            fixture.admission(), Clock.fixed(Instant.parse("2026-10-11T00:00:00Z"), ZoneOffset.UTC))
        assertEquals(unavailable(), provider.load(fixture.quran))
    }

    @Test fun unsafeEvidenceReferencesAreRejectedAtAdmissionBoundary() {
        val fixture = Fixture()
        listOf("../outside.json", "/outside.json", "fixture\\outside.json", "fixture//outside.json").forEach { path ->
            assertThrows(IllegalArgumentException::class.java) {
                fixture.admission().copy(evidenceSha256 = mapOf(path to "0".repeat(64)))
            }
        }
    }

    private fun unavailable() = ReviewedContentLoadResult.Unavailable(ReviewedContentUnavailableReason.INVALID_OR_CHANGED_SOURCE)
}
