package com.qurangarden.core.model

import java.time.Instant

enum class VerificationStatus {
    DRAFT,
    PENDING_REVIEW,
    VERIFIED,
    REJECTED,
}

/**
 * Immutable metadata for a complete Quran dataset. Declared counts, checksums and review
 * status do not themselves verify a payload, source authenticity or distribution rights.
 */
data class ContentManifest(
    val schemaVersion: Int,
    val contentVersion: String,
    val source: String,
    val checksumSha256: String,
    val surahCount: Int,
    val importedAt: Instant,
    val verificationStatus: VerificationStatus = VerificationStatus.DRAFT,
) {
    init {
        require(schemaVersion > 0) { "Schema version must be positive." }
        require(contentVersion.isNotBlank()) { "Content version must not be blank." }
        require(source.isNotBlank()) { "Content source must not be blank." }
        require(checksumSha256.matches(Regex("[0-9a-fA-F]{64}"))) {
            "Content checksum must be a SHA-256 hexadecimal digest."
        }
        require(surahCount == 114) { "A complete Quran manifest must declare 114 surahs." }
    }
}
