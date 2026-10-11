package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.PrimaryKey;

/** Optional private presets; absence keeps the existing parent/device preference. */
@Entity(tableName = "child_settings",
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE))
public final class ChildSettingsEntity {
    @PrimaryKey @NonNull public String childId = "";
    @Nullable public String uiLanguageTag;
    @Nullable public String avatarRef;
    public long updatedAtMillis;
}
