package com.qurangarden.app.data;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;

/** Every optional profile/plan read and mutation has an explicit owner. */
@Dao
public interface ChildProfilePlanDao {
    @Query("SELECT * FROM child_settings WHERE childId = :childId")
    @Nullable ChildSettingsEntity getSettings(String childId);

    @Query("SELECT * FROM memorization_plans WHERE childId = :childId")
    @Nullable MemorizationPlanEntity getPlan(String childId);

    @Upsert void upsertSettings(ChildSettingsEntity settings);
    @Upsert void upsertPlan(MemorizationPlanEntity plan);

    @Query("DELETE FROM child_settings WHERE childId = :childId")
    int deleteSettings(String childId);

    @Query("DELETE FROM memorization_plans WHERE childId = :childId")
    int deletePlan(String childId);

    /** A cleared, future-dated record must also precede its next local replacement. */
    @Query("SELECT updatedAtMillis FROM sync_revisions WHERE kind = :kind AND childId = :childId AND recordKey = :childId")
    @Nullable Long revisionTimestamp(String kind, String childId);
}
