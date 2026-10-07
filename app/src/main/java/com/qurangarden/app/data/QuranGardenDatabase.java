package com.qurangarden.app.data;

import android.content.Context;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

/** Mutable local family data only; Quran source assets have an independent lifecycle. */
@Database(entities = {ChildEntity.class, ProgressEntity.class, RecallAttemptEntity.class,
        SessionEntity.class, GardenUnlockEntity.class}, version = 1, exportSchema = true)
public abstract class QuranGardenDatabase extends RoomDatabase {
    public abstract QuranGardenDao dao();

    public static QuranGardenDatabase open(Context context) {
        return Room.databaseBuilder(context.getApplicationContext(), QuranGardenDatabase.class,
                "quran-garden.db").build();
    }
}
