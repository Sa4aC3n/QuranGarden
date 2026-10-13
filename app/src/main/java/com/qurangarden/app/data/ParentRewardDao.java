package com.qurangarden.app.data;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface ParentRewardDao {
    @Query("SELECT * FROM parent_reward_definitions WHERE childId = :childId ORDER BY updatedAtMillis, id")
    List<ParentRewardDefinitionEntity> definitions(String childId);
    @Query("SELECT * FROM parent_reward_grants WHERE childId = :childId ORDER BY occurredAtMillis, grantKey")
    List<ParentRewardGrantEntity> grants(String childId);
    @Query("SELECT * FROM parent_reward_redemptions WHERE childId = :childId ORDER BY requestedAtMillis, id")
    List<ParentRewardRedemptionEntity> redemptions(String childId);
    @Query("SELECT * FROM parent_reward_decisions WHERE childId = :childId ORDER BY occurredAtMillis, id")
    List<ParentRewardDecisionEntity> decisions(String childId);

    @Query("SELECT * FROM parent_reward_definitions WHERE id = :id")
    @Nullable ParentRewardDefinitionEntity definition(String id);
    @Query("SELECT * FROM parent_reward_grants WHERE grantKey = :key")
    @Nullable ParentRewardGrantEntity grant(String key);
    @Query("SELECT * FROM parent_reward_redemptions WHERE id = :id")
    @Nullable ParentRewardRedemptionEntity redemption(String id);
    @Query("SELECT * FROM parent_reward_decisions WHERE id = :id")
    @Nullable ParentRewardDecisionEntity decision(String id);

    @Insert(onConflict = OnConflictStrategy.ABORT) void insertDefinition(ParentRewardDefinitionEntity value);
    @Insert(onConflict = OnConflictStrategy.ABORT) void insertGrant(ParentRewardGrantEntity value);
    @Insert(onConflict = OnConflictStrategy.ABORT) void insertRedemption(ParentRewardRedemptionEntity value);
    @Insert(onConflict = OnConflictStrategy.ABORT) void insertDecision(ParentRewardDecisionEntity value);

    /** Scoped UPDATE preserves all historical snapshots; no REPLACE operation can cascade. */
    @Query("UPDATE parent_reward_definitions SET kind=:kind, title=:title, costStars=:costStars, active=:active, updatedAtMillis=:updatedAtMillis WHERE childId=:childId AND id=:id")
    int updateDefinition(String childId, String id, String kind, String title, int costStars,
            boolean active, long updatedAtMillis);

    @Query("SELECT COUNT(*) FROM parent_reward_definitions") int definitionCount();
    @Query("SELECT COUNT(*) FROM parent_reward_grants") int grantCount();
    @Query("SELECT COUNT(*) FROM parent_reward_redemptions") int redemptionCount();
    @Query("SELECT COUNT(*) FROM parent_reward_decisions") int decisionCount();
    @Query("SELECT COALESCE(SUM(costStars),0) FROM parent_reward_redemptions") long claimCount();

    @Query("SELECT EXISTS(SELECT 1 FROM parent_reward_definitions WHERE id=:id AND (:kind!='REWARD_DEFINITION' OR childId!=:childId)) OR EXISTS(SELECT 1 FROM parent_reward_redemptions WHERE id=:id AND (:kind!='REWARD_REDEMPTION' OR childId!=:childId)) OR EXISTS(SELECT 1 FROM parent_reward_redemptions WHERE rewardId=:id AND (:kind!='REWARD_DEFINITION' OR childId!=:childId)) OR EXISTS(SELECT 1 FROM parent_reward_decisions WHERE id=:id AND (:kind!='REWARD_DECISION' OR childId!=:childId)) OR EXISTS(SELECT 1 FROM sync_revisions WHERE recordKey=:id AND kind IN ('REWARD_DEFINITION','REWARD_REDEMPTION','REWARD_DECISION') AND (kind!=:kind OR childId!=:childId OR deleted=1))")
    boolean identityConflict(String id, String childId, String kind);

    @Query("SELECT EXISTS(SELECT 1 FROM sync_revisions WHERE kind='REWARD_GRANT' AND recordKey=:key AND (childId!=:childId OR deleted=1))")
    boolean grantIdentityConflict(String key, String childId);
}
