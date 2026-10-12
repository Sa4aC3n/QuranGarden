package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.PrimaryKey;

@Entity(tableName = "session_state",
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE))
public final class SessionEntity {
    @PrimaryKey @NonNull public String childId = "";
    public int surah;
    public int rangeStart;
    public int rangeEnd;
    @NonNull public String step = "";
    public int repeatIndex;
    public boolean recallSuccess;
    public boolean linked;
    public boolean parentConfirmed;
    public long startedAtMillis;
    public Long completedAtMillis;
    public boolean textRevealed;
}
