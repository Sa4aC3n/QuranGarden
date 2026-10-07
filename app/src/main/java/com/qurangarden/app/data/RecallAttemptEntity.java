package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "recall_attempts",
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE),
        indices = @Index("childId"))
public final class RecallAttemptEntity {
    @PrimaryKey @NonNull public String eventId = "";
    @NonNull public String childId = "";
    public int surah;
    public int ayah;
    public boolean recalledWithoutText;
    public boolean connectedRecall;
    public boolean parentConfirmed;
    public long occurredAtMillis;
}
