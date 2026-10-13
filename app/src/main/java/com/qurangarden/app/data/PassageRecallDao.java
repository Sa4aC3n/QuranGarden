package com.qurangarden.app.data;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface PassageRecallDao {
    /** Immutable global event identity prevents reuse across children. */
    @Query("SELECT * FROM passage_attempts WHERE eventId = :eventId")
    @Nullable PassageAttemptEntity get(String eventId);

    @Query("SELECT * FROM passage_attempts WHERE childId = :childId ORDER BY occurredAtMillis, eventId")
    List<PassageAttemptEntity> list(String childId);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insert(PassageAttemptEntity evidence);

    @Query("SELECT EXISTS(SELECT 1 FROM recall_attempts WHERE eventId = :eventId)")
    boolean legacyEventExists(String eventId);

    @Query("SELECT EXISTS(SELECT 1 FROM sync_revisions WHERE kind = 'ATTEMPT' AND recordKey = :eventId AND (childId != :childId OR deleted = 1))")
    boolean legacyEventIdentityConflict(String eventId, String childId);

    @Query("SELECT EXISTS(SELECT 1 FROM exercise_attempts WHERE exerciseId = :eventId) OR EXISTS(SELECT 1 FROM sync_revisions WHERE recordKey = :eventId AND (kind IN ('ATTEMPT', 'EXERCISE_ATTEMPT') OR (kind = 'PASSAGE_ATTEMPT' AND (childId != :childId OR deleted = 1))))")
    boolean conflictingEventIdentity(String eventId, String childId);

    @Query("SELECT EXISTS(SELECT 1 FROM passage_attempts WHERE eventId = :eventId) OR EXISTS(SELECT 1 FROM sync_revisions WHERE kind = 'PASSAGE_ATTEMPT' AND recordKey = :eventId)")
    boolean passageEventIdentityExists(String eventId);
}
