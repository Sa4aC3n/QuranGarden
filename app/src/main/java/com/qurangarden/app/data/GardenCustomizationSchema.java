package com.qurangarden.app.data;

import androidx.sqlite.db.SupportSQLiteDatabase;

public final class GardenCustomizationSchema {
    private GardenCustomizationSchema() { }
    public static void create(SupportSQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `garden_customizations` (`childId` TEXT NOT NULL, `selectedRuleId` TEXT, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`childId`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
    }
}
