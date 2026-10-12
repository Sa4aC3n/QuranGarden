package com.qurangarden.core.model

import java.time.Instant
import java.util.Collections

/** Private child preferences. Missing choices inherit the parent's language and default avatar. */
data class ChildSettings(
    val childId: ChildId,
    val uiLanguage: AppLanguage? = null,
    val avatarRef: String? = null,
    val updatedAt: Instant,
) {
    init {
        require(avatarRef == null || avatarRef in SUPPORTED_AVATAR_REFS) {
            "Choose a supported local avatar preset."
        }
        require(!updatedAt.isBefore(Instant.EPOCH)) { "Settings time must be nonnegative." }
    }

    fun effectiveLanguage(parentLanguage: AppLanguage): AppLanguage = uiLanguage ?: parentLanguage

    companion object {
        /** Identifiers only: no photos, URLs, uploads or religious source content. */
        val SUPPORTED_AVATAR_REFS: Set<String> = Collections.unmodifiableSet(
            linkedSetOf("seedling", "leaf", "flower", "tree"),
        )
    }
}
