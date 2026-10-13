package com.qurangarden.app.journey;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ColumnInfo;
import androidx.room.ForeignKey;
import androidx.room.Index;

@Entity(tableName = "daily_journey_items", primaryKeys = {"childId", "localDate", "journeyType", "stepIndex"},
        foreignKeys = @ForeignKey(entity = JourneyEntity.class,
                parentColumns = {"childId", "localDate", "journeyType"},
                childColumns = {"childId", "localDate", "journeyType"}, onDelete = ForeignKey.CASCADE),
        indices = @Index({"childId", "localDate", "journeyType"}))
public final class JourneyItemEntity {
    @NonNull public String childId = "";
    @NonNull public String localDate = "";
    @NonNull public String journeyType = "";
    public int stepIndex;
    @NonNull public String kind = "";
    @NonNull public String targetAyahs = "[]";
    @NonNull public String status = "";
    public String unavailableReason;
    public String contentId;
    public Long completedAtMillis;
    @NonNull public String evidenceEventIds = "[]";
    @NonNull @ColumnInfo(defaultValue = "'[]'") public String passageRecallTargets = "[]";
}
