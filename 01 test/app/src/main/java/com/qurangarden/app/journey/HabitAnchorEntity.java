package com.qurangarden.app.journey;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import com.qurangarden.app.data.ChildEntity;

@Entity(tableName = "habit_anchors", primaryKeys = {"childId", "id"},
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE),
        indices = @Index("childId"))
public final class HabitAnchorEntity {
    @NonNull public String childId = "";
    @NonNull public String id = "";
    @NonNull public String anchorType = "";
    @NonNull public String labelAr = "";
    @NonNull public String labelEn = "";
    public Integer clockMinutes;
    public boolean enabled;
    @NonNull public String journeyType = "";
}
