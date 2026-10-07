package com.qurangarden.app.journey;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.PrimaryKey;
import com.qurangarden.app.data.ChildEntity;

@Entity(tableName = "companion_state",
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE))
public final class CompanionEntity {
    @PrimaryKey @NonNull public String childId = "";
    @NonNull public String mode = "";
    @NonNull public String ayahs = "[]";
    public int repeatCount;
    public int currentAyahIndex;
    public int currentRepeatIndex;
}
