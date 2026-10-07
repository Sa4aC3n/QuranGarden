package com.qurangarden.app.sync;

import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;
import java.util.List;

@Dao
public interface SyncDao {
    @Query("SELECT * FROM sync_identity WHERE id = 1")
    SyncIdentityEntity identity();
    @Query("SELECT * FROM sync_revisions ORDER BY kind, childId, recordKey")
    List<SyncRevisionEntity> revisions();
    @Upsert void upsertIdentity(SyncIdentityEntity identity);
    @Upsert void upsertRevision(SyncRevisionEntity revision);
}
