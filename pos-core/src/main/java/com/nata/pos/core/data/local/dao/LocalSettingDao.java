package com.nata.pos.core.data.local.dao;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.nata.pos.core.data.local.entity.LocalSettingEntity;

import java.util.List;

@Dao
public interface LocalSettingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(@NonNull LocalSettingEntity setting);

    @Nullable
    @Query("SELECT setting_value FROM local_settings WHERE setting_key = :key LIMIT 1")
    String getValue(@NonNull String key);

    @Query("DELETE FROM local_settings WHERE setting_key IN (:keys)")
    void deleteByKeys(@NonNull List<String> keys);

    @Query("DELETE FROM local_settings")
    void deleteAll();
}
