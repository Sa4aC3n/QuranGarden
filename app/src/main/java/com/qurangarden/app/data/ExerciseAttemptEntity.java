package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Answer references and practice scores only. No source text or recitation/mastery claims. */
@Entity(tableName = "exercise_attempts", foreignKeys = @ForeignKey(entity = ChildEntity.class,
        parentColumns = "id", childColumns = "childId", onDelete = ForeignKey.CASCADE),
        indices = @Index("childId"))
public final class ExerciseAttemptEntity {
    @PrimaryKey @NonNull public String exerciseId = "";
    @NonNull public String childId = "";
    @NonNull public String sessionId = "";
    @NonNull public String kind = "";
    public int surah;
    public int startAyah;
    public int endAyah;
    public int correctItems;
    public int totalItems;
    public boolean assisted;
    public boolean selfReported;
    public boolean audioRequested;
    @Nullable public String selectedChoiceId;
    @NonNull public String orderedAyahs = "[]";
    public long occurredAtMillis;
}
