package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.PrimaryKey;

/** Daily quantity is owned by child_profiles and is not duplicated here. */
@Entity(tableName = "memorization_plans",
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE))
public final class MemorizationPlanEntity {
    @PrimaryKey @NonNull public String childId = "";
    public int surah;
    public int startAyah;
    public int endAyah;
    public int memorizationDaysMask;
    public int reviewDaysMask;
    @Nullable public Integer weeklyTargetAyahs;
    public int planAlgorithmVersion;
    public long updatedAtMillis;
}
