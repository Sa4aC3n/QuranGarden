package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

@Entity(tableName = "garden_unlocks", primaryKeys = {"childId", "ruleId"},
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE),
        indices = @Index("childId"))
public final class GardenUnlockEntity {
    @NonNull public String childId = "";
    @NonNull public String ruleId = "";
    @NonNull public String eventId = "";
}
