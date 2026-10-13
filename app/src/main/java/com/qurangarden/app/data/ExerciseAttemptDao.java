package com.qurangarden.app.data;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface ExerciseAttemptDao {
    @Query("SELECT * FROM exercise_attempts WHERE exerciseId = :id")
    @Nullable ExerciseAttemptEntity get(String id);

    @Query("SELECT * FROM exercise_attempts WHERE childId = :childId ORDER BY occurredAtMillis, exerciseId")
    List<ExerciseAttemptEntity> list(String childId);

    @Query("SELECT COUNT(*) FROM exercise_attempts")
    int count();

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insert(ExerciseAttemptEntity result);

    @Query("SELECT EXISTS(SELECT 1 FROM recall_attempts WHERE eventId = :id) OR EXISTS(SELECT 1 FROM passage_attempts WHERE eventId = :id) OR EXISTS(SELECT 1 FROM sync_revisions WHERE recordKey = :id AND (kind IN ('ATTEMPT', 'PASSAGE_ATTEMPT') OR (kind = 'EXERCISE_ATTEMPT' AND (childId != :childId OR deleted = 1))))")
    boolean conflictingIdentity(String id, String childId);

    @Query("SELECT EXISTS(SELECT 1 FROM exercise_attempts WHERE exerciseId = :id) OR EXISTS(SELECT 1 FROM sync_revisions WHERE kind = 'EXERCISE_ATTEMPT' AND recordKey = :id)")
    boolean identityExists(String id);
}
