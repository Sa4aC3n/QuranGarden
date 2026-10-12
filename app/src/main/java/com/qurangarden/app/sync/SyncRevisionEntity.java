package com.qurangarden.app.sync;

import androidx.annotation.NonNull;
import androidx.room.Entity;

/** No child FK: deletion markers must survive the child cascade. */
@Entity(tableName = "sync_revisions", primaryKeys = {"kind", "childId", "recordKey"})
public final class SyncRevisionEntity {
    @NonNull public String kind = "";
    @NonNull public String childId = "";
    @NonNull public String recordKey = "";
    public long counter;
    @NonNull public String deviceId = "";
    public long updatedAtMillis;
    public boolean deleted;
}
