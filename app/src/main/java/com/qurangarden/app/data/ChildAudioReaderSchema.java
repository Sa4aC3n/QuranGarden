package com.qurangarden.app.data;

import androidx.sqlite.db.SupportSQLiteDatabase;

/** A new owned table without changing settings, plans, challenge storage or source assets. */
public final class ChildAudioReaderSchema {
    private ChildAudioReaderSchema() { }
    public static void create(SupportSQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `child_audio_readers` (`childId` TEXT NOT NULL, `readerRef` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`childId`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
    }
}
