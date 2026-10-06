package com.qurangarden.core.model

import java.time.Instant

enum class AgeBand {
    AGES_4_TO_6,
    AGES_7_TO_9,
    AGES_10_TO_12,
    AGES_13_AND_UP,
}

enum class AppLanguage(val languageTag: String) {
    ARABIC("ar"),
    ENGLISH("en"),
}

/** Phase 0 supports private preset avatar references only. */
enum class AvatarType {
    PRESET,
}

/** Local profile metadata; a display name may be a pseudonym. */
data class ChildProfile(
    val id: ChildId,
    val parentScopeId: String,
    val displayName: String,
    val ageBand: AgeBand,
    val uiLanguage: AppLanguage,
    val avatarType: AvatarType,
    val avatarRef: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(parentScopeId.isNotBlank()) { "Parent scope must not be blank." }
        require(displayName.isNotBlank()) { "Display name must not be blank." }
        require(avatarRef == null || avatarRef.isNotBlank()) { "Avatar reference must not be blank." }
        require(!updatedAt.isBefore(createdAt)) { "Profile update cannot precede creation." }
    }
}
