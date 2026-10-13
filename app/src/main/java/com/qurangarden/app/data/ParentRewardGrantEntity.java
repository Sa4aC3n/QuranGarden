package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Immutable star issuance from an actual newly credited, owned single-ayah review event. */
@Entity(tableName = "parent_reward_grants", foreignKeys = @ForeignKey(entity = ChildEntity.class,
        parentColumns = "id", childColumns = "childId", onDelete = ForeignKey.CASCADE), indices = @Index("childId"))
public final class ParentRewardGrantEntity {
    @PrimaryKey @NonNull public String grantKey = "";
    @NonNull public String childId = "";
    @NonNull public String recallEventId = "";
    public int surah;
    public int ayah;
    public int reviewAlgorithmVersion;
    public int creditedRecallCount;
    public long occurredAtMillis;
}
