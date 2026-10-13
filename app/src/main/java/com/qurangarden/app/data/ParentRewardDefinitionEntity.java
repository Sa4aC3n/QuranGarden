package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Optional parent-owned definitions; archiving never deletes historical requests. */
@Entity(tableName = "parent_reward_definitions", foreignKeys = @ForeignKey(entity = ChildEntity.class,
        parentColumns = "id", childColumns = "childId", onDelete = ForeignKey.CASCADE), indices = @Index("childId"))
public final class ParentRewardDefinitionEntity {
    @PrimaryKey @NonNull public String id = "";
    @NonNull public String childId = "";
    @NonNull public String kind = "";
    @NonNull public String title = "";
    public int costStars;
    public boolean active;
    public long updatedAtMillis;
}
