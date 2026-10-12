package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ColumnInfo;
import androidx.room.PrimaryKey;

/** An alias and age band only; no real-name or birth-date requirement. */
@Entity(tableName = "child_profiles")
public final class ChildEntity {
    @PrimaryKey @NonNull public String id = "";
    @NonNull public String name = "";
    @NonNull public String ageBand = "";
    public long createdAtMillis;
    @ColumnInfo(defaultValue = "0") public long updatedAtMillis;
    public int dailyAyahs;
}
