package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Immutable request snapshot and exact grant reservations, never a mutable negative balance. */
@Entity(tableName = "parent_reward_redemptions", foreignKeys = @ForeignKey(entity = ChildEntity.class,
        parentColumns = "id", childColumns = "childId", onDelete = ForeignKey.CASCADE), indices = @Index("childId"))
public final class ParentRewardRedemptionEntity {
    @PrimaryKey @NonNull public String id = "";
    @NonNull public String childId = "";
    @NonNull public String rewardId = "";
    @NonNull public String kind = "";
    @NonNull public String title = "";
    public int costStars;
    @NonNull public String grantKeys = "[]";
    public long requestedAtMillis;
}
