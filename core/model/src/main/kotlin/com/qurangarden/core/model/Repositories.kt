package com.qurangarden.core.model

import kotlinx.coroutines.flow.Flow

/**
 * Local-first profile port. Implementations must scope every operation to [parentScopeId],
 * including mutations, and emit committed local state. Authorization is a separate boundary.
 */
interface ChildProfileRepository {
    fun observeProfiles(parentScopeId: String): Flow<List<ChildProfile>>

    suspend fun getProfile(parentScopeId: String, childId: ChildId): ChildProfile?

    /** Reject a profile whose parent scope differs from the operation's scope. */
    suspend fun upsertProfile(parentScopeId: String, profile: ChildProfile)

    /** Deletes only the specified profile and its owned data in the specified parent scope. */
    suspend fun deleteProfile(parentScopeId: String, childId: ChildId)
}

/**
 * Local-first progress port. Implementations must constrain queries to the supplied child
 * and preserve the composite [ProgressKey] identity during writes, restores and future sync.
 */
interface ChildProgressRepository {
    fun observeProgress(childId: ChildId): Flow<List<AyahProgress>>

    suspend fun getProgress(key: ProgressKey): AyahProgress?

    /** Reject a snapshot whose child ID differs from the operation's child ID. */
    suspend fun upsertProgress(childId: ChildId, progress: AyahProgress)
}
