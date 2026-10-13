package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Separate evidence for an uninterrupted range; legacy individual-ayah attempts stay unchanged. */
@Entity(tableName = "passage_attempts",
        foreignKeys = @ForeignKey(entity = ChildEntity.class, parentColumns = "id",
                childColumns = "childId", onDelete = ForeignKey.CASCADE),
        indices = @Index("childId"))
public final class PassageAttemptEntity {
    @PrimaryKey @NonNull public String eventId = "";
    @NonNull public String childId = "";
    @NonNull public String kind = "";
    public int surah;
    public int startAyah;
    public int endAyah;
    public int anchorAyah;
    public boolean hiddenText;
    public boolean continuous;
    public boolean assisted;
    public boolean succeeded;
    public boolean parentConfirmed;
    public long occurredAtMillis;
}
