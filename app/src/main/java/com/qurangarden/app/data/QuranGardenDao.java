package com.qurangarden.app.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Upsert;
import androidx.annotation.Nullable;
import java.util.List;

/** Every owned-data read/update/delete has an explicit child boundary. */
@Dao
public interface QuranGardenDao {
    // Enumerating profile aliases is the parent's local profile picker, not a progress query.
    @Query("SELECT * FROM child_profiles ORDER BY createdAtMillis, id")
    List<ChildEntity> listChildren();

    @Query("SELECT * FROM child_profiles WHERE id = :childId")
    @Nullable
    ChildEntity getChild(String childId);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertChild(ChildEntity child);

    /** SQLite UPDATE preserves child-owned foreign keys; replacing a parent row would cascade. */
    @Upsert
    void upsertChild(ChildEntity child);

    @Query("UPDATE child_profiles SET dailyAyahs = :dailyAyahs, updatedAtMillis = MAX(updatedAtMillis, :updatedAtMillis) WHERE id = :childId")
    int updatePlan(String childId, int dailyAyahs, long updatedAtMillis);

    @Query("DELETE FROM child_profiles WHERE id = :childId")
    int deleteChild(String childId);

    @Query("SELECT * FROM ayah_progress WHERE childId = :childId ORDER BY surah, ayah")
    List<ProgressEntity> listProgress(String childId);

    @Query("SELECT * FROM ayah_progress WHERE childId = :childId AND surah = :surah AND ayah = :ayah")
    @Nullable
    ProgressEntity getProgress(String childId, int surah, int ayah);

    @Upsert
    void upsertProgress(ProgressEntity progress);

    @Query("SELECT * FROM recall_attempts WHERE childId = :childId AND eventId = :eventId")
    @Nullable
    RecallAttemptEntity getAttempt(String childId, String eventId);

    @Query("SELECT COUNT(*) FROM recall_attempts WHERE childId = :childId")
    int countAttempts(String childId);

    @Query("SELECT * FROM recall_attempts WHERE childId = :childId ORDER BY occurredAtMillis, eventId")
    List<RecallAttemptEntity> listAttempts(String childId);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertAttempt(RecallAttemptEntity attempt);

    @Query("SELECT * FROM session_state WHERE childId = :childId")
    @Nullable
    SessionEntity getSession(String childId);

    @Upsert
    void upsertSession(SessionEntity session);

    @Query("DELETE FROM session_state WHERE childId = :childId")
    void deleteSession(String childId);

    @Query("SELECT * FROM garden_unlocks WHERE childId = :childId ORDER BY ruleId")
    List<GardenUnlockEntity> listUnlocks(String childId);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertUnlock(GardenUnlockEntity unlock);
}
