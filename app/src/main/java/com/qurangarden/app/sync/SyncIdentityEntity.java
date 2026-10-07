package com.qurangarden.app.sync;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "sync_identity")
public final class SyncIdentityEntity {
    @PrimaryKey public int id = 1;
    @NonNull public String familyId = "";
    @NonNull public String deviceId = "";
    public long sequence;
    public boolean suppressTracking;
}
