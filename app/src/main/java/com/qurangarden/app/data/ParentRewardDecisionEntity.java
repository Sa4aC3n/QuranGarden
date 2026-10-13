package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Immutable fresh-parent action; delivery references the approval that the parent follows. */
@Entity(tableName = "parent_reward_decisions", foreignKeys = @ForeignKey(entity = ChildEntity.class,
        parentColumns = "id", childColumns = "childId", onDelete = ForeignKey.CASCADE), indices = @Index("childId"))
public final class ParentRewardDecisionEntity {
    @PrimaryKey @NonNull public String id = "";
    @NonNull public String childId = "";
    @NonNull public String redemptionId = "";
    @NonNull public String kind = "";
    public long occurredAtMillis;
    @Nullable public String approvalId;
}
