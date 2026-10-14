package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.PrimaryKey;

/** Absence inherits the original reader. No preference is manufactured by startup/migration. */
@Entity(tableName = "child_audio_readers", foreignKeys = @ForeignKey(entity = ChildEntity.class,
        parentColumns = "id", childColumns = "childId", onDelete = ForeignKey.CASCADE))
public final class ChildAudioReaderEntity {
    @PrimaryKey @NonNull public String childId = "";
    @NonNull public String readerRef = "";
    public long updatedAtMillis;
}
