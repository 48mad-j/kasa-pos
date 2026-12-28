package com.nata.pos.core.data.local.dao;

import androidx.annotation.NonNull;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.nata.pos.core.data.local.entity.StockPriceLogEntity;

import java.util.List;

@Dao
public interface StockLogDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insert(@NonNull StockPriceLogEntity log);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertAll(@NonNull List<StockPriceLogEntity> logs);

    @NonNull
    @Query("SELECT * FROM stock_price_logs WHERE store_id = :storeId ORDER BY created_at DESC")
    List<StockPriceLogEntity> getAllForStore(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM stock_price_logs WHERE store_id = :storeId ORDER BY created_at DESC LIMIT :limit")
    List<StockPriceLogEntity> getRecentForStore(@NonNull String storeId, int limit);

    @NonNull
    @Query("SELECT * FROM stock_price_logs WHERE store_id = :storeId AND action_type = :actionType ORDER BY created_at DESC LIMIT :limit")
    List<StockPriceLogEntity> getRecentByAction(@NonNull String storeId, @NonNull String actionType, int limit);

    @NonNull
    @Query("SELECT * FROM stock_price_logs WHERE store_id = :storeId AND action_type = :actionType AND created_at >= :fromUtcIso ORDER BY created_at DESC LIMIT :limit")
    List<StockPriceLogEntity> getByActionSince(
            @NonNull String storeId,
            @NonNull String actionType,
            @NonNull String fromUtcIso,
            int limit);

    @Query("SELECT COUNT(*) FROM stock_price_logs WHERE actor_user_id = :userId")
    int countByActor(@NonNull String userId);

    @Query("DELETE FROM stock_price_logs")
    void deleteAll();
}
