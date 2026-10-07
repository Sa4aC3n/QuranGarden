package com.qurangarden.app.journey;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import com.qurangarden.app.data.ChildEntity;

@Entity(tableName = "daily_journeys", primaryKeys = {"childId", "localDate", "journeyType"},
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE),
        indices = @Index("childId"))
public final class JourneyEntity {
    @NonNull public String childId = "";
    @NonNull public String localDate = "";
    @NonNull public String journeyType = "";
    @NonNull public String zoneId = "";
    public long generatedAtMillis;
    public boolean reviewOnly;
    public int generationAlgorithmVersion;
    public int reviewAlgorithmVersion;
    public Long completedAtMillis;
}
