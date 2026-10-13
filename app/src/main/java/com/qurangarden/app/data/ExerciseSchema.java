package com.qurangarden.app.data;

import androidx.sqlite.db.SupportSQLiteDatabase;

/** Included in unpublished v4, retaining all published v1–v3 tables and historical rows. */
public final class ExerciseSchema {
    private ExerciseSchema() { }
    public static void create(SupportSQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `exercise_attempts` (`exerciseId` TEXT NOT NULL, `childId` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `kind` TEXT NOT NULL, `surah` INTEGER NOT NULL, `startAyah` INTEGER NOT NULL, `endAyah` INTEGER NOT NULL, `correctItems` INTEGER NOT NULL, `totalItems` INTEGER NOT NULL, `assisted` INTEGER NOT NULL, `selfReported` INTEGER NOT NULL, `audioRequested` INTEGER NOT NULL, `selectedChoiceId` TEXT, `orderedAyahs` TEXT NOT NULL, `occurredAtMillis` INTEGER NOT NULL, PRIMARY KEY(`exerciseId`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_exercise_attempts_childId` ON `exercise_attempts` (`childId`)");
    }
}
