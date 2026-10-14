package com.qurangarden.app.data;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.qurangarden.app.journey.CompanionEntity;
import com.qurangarden.app.journey.HabitAnchorEntity;
import com.qurangarden.app.journey.JourneyDao;
import com.qurangarden.app.journey.JourneyEntity;
import com.qurangarden.app.journey.JourneyItemEntity;
import com.qurangarden.app.journey.JourneySchema;
import com.qurangarden.app.sync.SyncDao;
import com.qurangarden.app.sync.SyncIdentityEntity;
import com.qurangarden.app.sync.SyncRevisionEntity;
import com.qurangarden.app.sync.SyncSchema;

/** Mutable local family data only; Quran source assets have an independent lifecycle. */
@Database(entities = {ChildEntity.class, ProgressEntity.class, RecallAttemptEntity.class,
        SessionEntity.class, GardenUnlockEntity.class, JourneyEntity.class, JourneyItemEntity.class,
        HabitAnchorEntity.class, CompanionEntity.class, SyncIdentityEntity.class,
        SyncRevisionEntity.class, ChildSettingsEntity.class,
        MemorizationPlanEntity.class, PassageAttemptEntity.class, ExerciseAttemptEntity.class,
        ParentRewardDefinitionEntity.class, ParentRewardGrantEntity.class,
        ParentRewardRedemptionEntity.class, ParentRewardDecisionEntity.class,
        GardenCustomizationEntity.class, FamilyChallengeLedgerEntity.class, ChildAudioReaderEntity.class}, version = 7, exportSchema = true)
public abstract class QuranGardenDatabase extends RoomDatabase {
    public abstract QuranGardenDao dao();
    public abstract JourneyDao journeyDao();
    public abstract SyncDao syncDao();
    public abstract ChildProfilePlanDao childProfilePlanDao();
    public abstract PassageRecallDao passageRecallDao();
    public abstract ExerciseAttemptDao exerciseAttemptDao();
    public abstract ParentRewardDao parentRewardDao();
    public abstract GardenCustomizationDao gardenCustomizationDao();
    public abstract FamilyChallengeDao familyChallengeDao();
    public abstract ChildAudioReaderDao childAudioReaderDao();

    /** Adds new owned-data tables while retaining the original children and all recall history. */
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE child_profiles ADD COLUMN updatedAtMillis INTEGER NOT NULL DEFAULT 0");
            database.execSQL("UPDATE child_profiles SET updatedAtMillis = createdAtMillis");
            JourneySchema.create(database);
            SyncSchema.INSTANCE.createTables(database);
            SyncSchema.INSTANCE.initialize(database);
        }
    };

    /** Existing children retain language/plan fallback until the parent makes an explicit choice. */
    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override public void migrate(@NonNull SupportSQLiteDatabase database) {
            ChildProfilePlanSchema.create(database);
            SyncSchema.INSTANCE.initialize(database);
        }
    };

    /** New passage evidence is separate; every historical row and mastery count is retained. */
    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override public void migrate(@NonNull SupportSQLiteDatabase database) {
            PassageSchema.create(database);
            ExerciseSchema.create(database);
            SyncSchema.INSTANCE.initialize(database);
        }
    };

    /** Optional earned rewards are separate ledgers. Existing learning rows receive no grants. */
    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override public void migrate(@NonNull SupportSQLiteDatabase database) {
            ParentRewardSchema.create(database);
            GardenCustomizationSchema.create(database);
            database.execSQL("ALTER TABLE daily_journey_items ADD COLUMN passageRecallTargets TEXT NOT NULL DEFAULT '[]'");
            SyncSchema.INSTANCE.initialize(database);
        }
    };

    /** Private challenges are family-owned; deletion of a child never cascades another child. */
    public static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override public void migrate(@NonNull SupportSQLiteDatabase database) {
            FamilyChallengeSchema.INSTANCE.create(database);
            SyncSchema.INSTANCE.initialize(database);
        }
    };

    /** No rows are seeded: absence keeps the original reader until an explicit parent choice. */
    public static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override public void migrate(@NonNull SupportSQLiteDatabase database) {
            ChildAudioReaderSchema.create(database);
            SyncSchema.INSTANCE.initialize(database);
        }
    };

    /** Family/device identity and tracking are local metadata, never a cloud opt-in or login. */
    public static final Callback CALLBACK = new Callback() {
        @Override public void onCreate(@NonNull SupportSQLiteDatabase database) {
            SyncSchema.INSTANCE.initialize(database);
        }

        @Override public void onOpen(@NonNull SupportSQLiteDatabase database) {
            SyncSchema.INSTANCE.initialize(database);
        }
    };

    public static QuranGardenDatabase open(Context context) {
        return Room.databaseBuilder(context.getApplicationContext(), QuranGardenDatabase.class,
                "quran-garden.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .addCallback(CALLBACK).build();
    }
}
