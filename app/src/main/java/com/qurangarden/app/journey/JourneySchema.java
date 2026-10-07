package com.qurangarden.app.journey;

import androidx.sqlite.db.SupportSQLiteDatabase;

/** Additive schema only, shared by the app's non-destructive migration and its tests. */
public final class JourneySchema {
    private JourneySchema() { }

    public static void create(SupportSQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `daily_journeys` (`childId` TEXT NOT NULL, `localDate` TEXT NOT NULL, `journeyType` TEXT NOT NULL, `zoneId` TEXT NOT NULL, `generatedAtMillis` INTEGER NOT NULL, `reviewOnly` INTEGER NOT NULL, `generationAlgorithmVersion` INTEGER NOT NULL, `reviewAlgorithmVersion` INTEGER NOT NULL, `completedAtMillis` INTEGER, PRIMARY KEY(`childId`, `localDate`, `journeyType`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_daily_journeys_childId` ON `daily_journeys` (`childId`)");
        database.execSQL("CREATE TABLE IF NOT EXISTS `daily_journey_items` (`childId` TEXT NOT NULL, `localDate` TEXT NOT NULL, `journeyType` TEXT NOT NULL, `stepIndex` INTEGER NOT NULL, `kind` TEXT NOT NULL, `targetAyahs` TEXT NOT NULL, `status` TEXT NOT NULL, `unavailableReason` TEXT, `contentId` TEXT, `completedAtMillis` INTEGER, `evidenceEventIds` TEXT NOT NULL, PRIMARY KEY(`childId`, `localDate`, `journeyType`, `stepIndex`), FOREIGN KEY(`childId`, `localDate`, `journeyType`) REFERENCES `daily_journeys`(`childId`, `localDate`, `journeyType`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_daily_journey_items_childId_localDate_journeyType` ON `daily_journey_items` (`childId`, `localDate`, `journeyType`)");
        database.execSQL("CREATE TABLE IF NOT EXISTS `habit_anchors` (`childId` TEXT NOT NULL, `id` TEXT NOT NULL, `anchorType` TEXT NOT NULL, `labelAr` TEXT NOT NULL, `labelEn` TEXT NOT NULL, `clockMinutes` INTEGER, `enabled` INTEGER NOT NULL, `journeyType` TEXT NOT NULL, PRIMARY KEY(`childId`, `id`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_anchors_childId` ON `habit_anchors` (`childId`)");
        database.execSQL("CREATE TABLE IF NOT EXISTS `companion_state` (`childId` TEXT NOT NULL, `mode` TEXT NOT NULL, `ayahs` TEXT NOT NULL, `repeatCount` INTEGER NOT NULL, `currentAyahIndex` INTEGER NOT NULL, `currentRepeatIndex` INTEGER NOT NULL, PRIMARY KEY(`childId`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
    }
}
