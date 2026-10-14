package com.qurangarden.app.data;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;

@Dao
public interface ChildAudioReaderDao {
    @Query("SELECT * FROM child_audio_readers WHERE childId=:childId")
    @Nullable ChildAudioReaderEntity selection(String childId);
    @Upsert void upsert(ChildAudioReaderEntity selection);
    @Query("SELECT updatedAtMillis FROM sync_revisions WHERE kind='CHILD_AUDIO_READER' AND childId=:childId AND recordKey=:childId")
    @Nullable Long revisionTimestamp(String childId);
}
