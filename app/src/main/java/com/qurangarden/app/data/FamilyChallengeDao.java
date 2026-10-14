package com.qurangarden.app.data;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;
import java.util.List;

@Dao
public interface FamilyChallengeDao {
    @Query("SELECT * FROM family_challenge_ledgers WHERE familyId = :familyId")
    @Nullable FamilyChallengeLedgerEntity get(String familyId);
    @Upsert void upsert(FamilyChallengeLedgerEntity ledger);
    @Query("DELETE FROM family_challenge_ledgers WHERE familyId != :familyId")
    void deleteOtherFamilies(String familyId);

    /** At most the agreed goal, one real granted record per due-review ordinal slot. */
    @Query("SELECT * FROM parent_reward_grants WHERE childId=:childId AND grantKey IN (SELECT MIN(grantKey) FROM parent_reward_grants WHERE childId=:childId AND occurredAtMillis>=:startMillis AND occurredAtMillis<=:endMillis GROUP BY childId,surah,ayah,creditedRecallCount) ORDER BY occurredAtMillis,grantKey LIMIT :maximum")
    List<ParentRewardGrantEntity> creditedWithin(String childId, long startMillis, long endMillis, int maximum);

    @Query("SELECT * FROM passage_attempts WHERE childId=:childId AND occurredAtMillis>=:startMillis AND occurredAtMillis<=:endMillis AND hiddenText=1 AND continuous=1 AND assisted=0 AND succeeded=1 AND parentConfirmed=1 ORDER BY occurredAtMillis,eventId LIMIT :maximum")
    List<PassageAttemptEntity> verifiedPassagesWithin(String childId, long startMillis, long endMillis, int maximum);
}
