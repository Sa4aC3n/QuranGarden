package com.qurangarden.app.data;

import androidx.sqlite.db.SupportSQLiteDatabase;

/** Adds optional child-owned rows without changing any existing table or seeding preferences. */
public final class ChildProfilePlanSchema {
    private ChildProfilePlanSchema() { }

    public static void create(SupportSQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `child_settings` (`childId` TEXT NOT NULL, `uiLanguageTag` TEXT, `avatarRef` TEXT, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`childId`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE TABLE IF NOT EXISTS `memorization_plans` (`childId` TEXT NOT NULL, `surah` INTEGER NOT NULL, `startAyah` INTEGER NOT NULL, `endAyah` INTEGER NOT NULL, `memorizationDaysMask` INTEGER NOT NULL, `reviewDaysMask` INTEGER NOT NULL, `weeklyTargetAyahs` INTEGER, `planAlgorithmVersion` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`childId`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
    }
}
