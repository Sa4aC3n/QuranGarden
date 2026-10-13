package com.qurangarden.app.data;

import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

@Dao
public interface GardenCustomizationDao {
    @Nullable @Query("SELECT * FROM garden_customizations WHERE childId=:childId")
    GardenCustomizationEntity selection(String childId);
    @Insert(onConflict = OnConflictStrategy.ABORT) void insert(GardenCustomizationEntity value);
    @Query("UPDATE garden_customizations SET selectedRuleId=:ruleId, updatedAtMillis=:updatedAtMillis WHERE childId=:childId")
    int update(String childId, @Nullable String ruleId, long updatedAtMillis);
}
