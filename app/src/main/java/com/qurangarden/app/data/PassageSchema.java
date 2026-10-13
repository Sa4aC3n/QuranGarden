package com.qurangarden.app.data;

import androidx.sqlite.db.SupportSQLiteDatabase;

/** Additive v4 migration: it neither copies nor reclassifies legacy recall events. */
public final class PassageSchema {
    private PassageSchema() { }

    public static void create(SupportSQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `passage_attempts` (`eventId` TEXT NOT NULL, `childId` TEXT NOT NULL, `kind` TEXT NOT NULL, `surah` INTEGER NOT NULL, `startAyah` INTEGER NOT NULL, `endAyah` INTEGER NOT NULL, `anchorAyah` INTEGER NOT NULL, `hiddenText` INTEGER NOT NULL, `continuous` INTEGER NOT NULL, `assisted` INTEGER NOT NULL, `succeeded` INTEGER NOT NULL, `parentConfirmed` INTEGER NOT NULL, `occurredAtMillis` INTEGER NOT NULL, PRIMARY KEY(`eventId`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_passage_attempts_childId` ON `passage_attempts` (`childId`)");
    }
}
