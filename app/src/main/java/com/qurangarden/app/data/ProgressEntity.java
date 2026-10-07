package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

@Entity(tableName = "ayah_progress", primaryKeys = {"childId", "surah", "ayah"},
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE),
        indices = @Index("childId"))
public final class ProgressEntity {
    @NonNull public String childId = "";
    public int surah;
    public int ayah;
    @NonNull public String status = "";
    public Long firstLearnedAtMillis;
    public Long lastRecallAtMillis;
    public Long lastReviewedAtMillis;
    public int successfulRecallCount;
    public int recentFailureCount;
    public double difficultyScore;
    public Long nextReviewAtMillis;
    public long updatedAtMillis;
    public int reviewAlgorithmVersion;
}
