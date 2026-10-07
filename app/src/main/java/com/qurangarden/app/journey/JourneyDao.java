package com.qurangarden.app.journey;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Upsert;
import java.util.List;

/** All reads and mutations are scoped by the child's stable UUID. */
@Dao
public interface JourneyDao {
    @Query("SELECT * FROM daily_journeys WHERE childId = :childId AND localDate = :localDate AND journeyType = :journeyType")
    @Nullable JourneyEntity getJourney(String childId, String localDate, String journeyType);

    @Query("SELECT * FROM daily_journeys WHERE childId = :childId ORDER BY localDate DESC, journeyType")
    List<JourneyEntity> listJourneys(String childId);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insertJourney(JourneyEntity journey);

    @Query("DELETE FROM daily_journeys WHERE childId = :childId AND localDate = :localDate AND journeyType = :journeyType")
    void deleteJourney(String childId, String localDate, String journeyType);

    @Query("SELECT * FROM daily_journey_items WHERE childId = :childId AND localDate = :localDate AND journeyType = :journeyType ORDER BY stepIndex")
    List<JourneyItemEntity> listItems(String childId, String localDate, String journeyType);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertItems(List<JourneyItemEntity> items);

    @Upsert void upsertItem(JourneyItemEntity item);

    @Query("UPDATE daily_journeys SET completedAtMillis = :atMillis WHERE childId = :childId AND localDate = :localDate AND journeyType = :journeyType")
    void completeJourney(String childId, String localDate, String journeyType, long atMillis);

    @Query("SELECT eventId FROM recall_attempts WHERE childId = :childId AND surah = :surah AND ayah = :ayah AND occurredAtMillis >= :sinceMillis AND occurredAtMillis <= :untilMillis AND recalledWithoutText = 1 AND connectedRecall = 1 AND parentConfirmed = 1 ORDER BY occurredAtMillis DESC, eventId LIMIT 1")
    @Nullable String latestVerifiedRecall(String childId, int surah, int ayah, long sinceMillis, long untilMillis);

    @Query("SELECT * FROM habit_anchors WHERE childId = :childId ORDER BY journeyType, id")
    List<HabitAnchorEntity> listAnchors(String childId);

    @Upsert void upsertAnchor(HabitAnchorEntity anchor);

    @Query("DELETE FROM habit_anchors WHERE childId = :childId AND id = :anchorId")
    int deleteAnchor(String childId, String anchorId);

    @Query("SELECT * FROM companion_state WHERE childId = :childId")
    @Nullable CompanionEntity getCompanion(String childId);

    @Upsert void upsertCompanion(CompanionEntity companion);

    @Query("DELETE FROM companion_state WHERE childId = :childId")
    void deleteCompanion(String childId);
}
