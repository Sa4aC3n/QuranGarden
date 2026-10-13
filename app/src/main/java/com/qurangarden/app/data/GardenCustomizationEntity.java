package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.PrimaryKey;

/** Optional explicit choice from this child's earned inventory. Null explicitly clears it. */
@Entity(tableName = "garden_customizations", foreignKeys = @ForeignKey(entity = ChildEntity.class,
        parentColumns = "id", childColumns = "childId", onDelete = ForeignKey.CASCADE))
public class GardenCustomizationEntity {
    @PrimaryKey @NonNull public String childId = "";
    @Nullable public String selectedRuleId;
    public long updatedAtMillis;
}
