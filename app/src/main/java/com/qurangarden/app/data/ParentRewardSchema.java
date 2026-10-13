package com.qurangarden.app.data;

import androidx.sqlite.db.SupportSQLiteDatabase;

/** Additive optional rewards. Creating these tables never turns historical progress into stars. */
public final class ParentRewardSchema {
    private ParentRewardSchema() { }
    public static void create(SupportSQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `parent_reward_definitions` (`id` TEXT NOT NULL, `childId` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `costStars` INTEGER NOT NULL, `active` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_parent_reward_definitions_childId` ON `parent_reward_definitions` (`childId`)");
        database.execSQL("CREATE TABLE IF NOT EXISTS `parent_reward_grants` (`grantKey` TEXT NOT NULL, `childId` TEXT NOT NULL, `recallEventId` TEXT NOT NULL, `surah` INTEGER NOT NULL, `ayah` INTEGER NOT NULL, `reviewAlgorithmVersion` INTEGER NOT NULL, `creditedRecallCount` INTEGER NOT NULL, `occurredAtMillis` INTEGER NOT NULL, PRIMARY KEY(`grantKey`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_parent_reward_grants_childId` ON `parent_reward_grants` (`childId`)");
        database.execSQL("CREATE TABLE IF NOT EXISTS `parent_reward_redemptions` (`id` TEXT NOT NULL, `childId` TEXT NOT NULL, `rewardId` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `costStars` INTEGER NOT NULL, `grantKeys` TEXT NOT NULL, `requestedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_parent_reward_redemptions_childId` ON `parent_reward_redemptions` (`childId`)");
        database.execSQL("CREATE TABLE IF NOT EXISTS `parent_reward_decisions` (`id` TEXT NOT NULL, `childId` TEXT NOT NULL, `redemptionId` TEXT NOT NULL, `kind` TEXT NOT NULL, `occurredAtMillis` INTEGER NOT NULL, `approvalId` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`childId`) REFERENCES `child_profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
        database.execSQL("CREATE INDEX IF NOT EXISTS `index_parent_reward_decisions_childId` ON `parent_reward_decisions` (`childId`)");
    }

    /** Defense in depth for direct SQL: immutable payloads and erased identities remain immutable. */
    public static void installGuards(SupportSQLiteDatabase database) {
        String[][] identityTables = {{"parent_reward_definitions", "REWARD_DEFINITION"},
                {"parent_reward_redemptions", "REWARD_REDEMPTION"},
                {"parent_reward_decisions", "REWARD_DECISION"}};
        for (String[] entry : identityTables) {
            String table = entry[0], kind = entry[1];
            database.execSQL("CREATE TRIGGER IF NOT EXISTS qg_reward_identity_" + table + " BEFORE INSERT ON " + table
                + " WHEN EXISTS(SELECT 1 FROM sync_revisions WHERE recordKey=NEW.id AND kind IN ('REWARD_DEFINITION','REWARD_REDEMPTION','REWARD_DECISION') AND (kind!='" + kind + "' OR childId!=NEW.childId OR deleted=1))"
                + " OR EXISTS(SELECT 1 FROM parent_reward_definitions WHERE id=NEW.id AND ('" + kind + "'!='REWARD_DEFINITION' OR childId!=NEW.childId))"
                + " OR EXISTS(SELECT 1 FROM parent_reward_redemptions WHERE id=NEW.id AND ('" + kind + "'!='REWARD_REDEMPTION' OR childId!=NEW.childId))"
                + " OR EXISTS(SELECT 1 FROM parent_reward_redemptions WHERE rewardId=NEW.id AND ('" + kind + "'!='REWARD_DEFINITION' OR childId!=NEW.childId))"
                + " OR EXISTS(SELECT 1 FROM parent_reward_decisions WHERE id=NEW.id AND ('" + kind + "'!='REWARD_DECISION' OR childId!=NEW.childId))"
                + " BEGIN SELECT RAISE(ABORT,'Reward identity cannot change kind, owner or deletion history'); END");
        }
        database.execSQL("CREATE TRIGGER IF NOT EXISTS qg_reward_grant_identity BEFORE INSERT ON parent_reward_grants WHEN NEW.grantKey != NEW.childId || ':credited-recall:' || NEW.recallEventId OR EXISTS(SELECT 1 FROM sync_revisions WHERE kind='REWARD_GRANT' AND recordKey=NEW.grantKey AND (childId!=NEW.childId OR deleted=1)) BEGIN SELECT RAISE(ABORT,'Reward grant identity is invalid or erased'); END");
        database.execSQL("CREATE TRIGGER IF NOT EXISTS qg_reward_definition_owner BEFORE UPDATE ON parent_reward_definitions WHEN NEW.id IS NOT OLD.id OR NEW.childId IS NOT OLD.childId BEGIN SELECT RAISE(ABORT,'Reward definition identity is immutable'); END");
        immutable(database, "parent_reward_grants", new String[]{"grantKey", "childId", "recallEventId", "surah", "ayah", "reviewAlgorithmVersion", "creditedRecallCount", "occurredAtMillis"});
        immutable(database, "parent_reward_redemptions", new String[]{"id", "childId", "rewardId", "kind", "title", "costStars", "grantKeys", "requestedAtMillis"});
        immutable(database, "parent_reward_decisions", new String[]{"id", "childId", "redemptionId", "kind", "occurredAtMillis", "approvalId"});
    }
    private static void immutable(SupportSQLiteDatabase database, String table, String[] columns) {
        StringBuilder condition = new StringBuilder();
        for (String column : columns) {
            if (condition.length() > 0) condition.append(" OR ");
            condition.append("NEW.").append(column).append(" IS NOT OLD.").append(column);
        }
        database.execSQL("CREATE TRIGGER IF NOT EXISTS qg_reward_immutable_" + table + " BEFORE UPDATE ON " + table
            + " WHEN " + condition + " BEGIN SELECT RAISE(ABORT,'Reward ledger payload is immutable'); END");
    }
}
