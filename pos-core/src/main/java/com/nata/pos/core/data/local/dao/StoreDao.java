package com.nata.pos.core.data.local.dao;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.nata.pos.core.data.local.entity.StoreEntity;

import java.util.List;

@Dao
public interface StoreDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insert(@NonNull StoreEntity store);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertAll(@NonNull List<StoreEntity> stores);

    @Update
    void update(@NonNull StoreEntity store);

    @Nullable
    @Query("SELECT * FROM stores LIMIT 1")
    StoreEntity getPrimaryStore();

    @Nullable
    @Query("SELECT * FROM stores WHERE store_id = :storeId LIMIT 1")
    StoreEntity getById(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM stores WHERE store_id = :storeId")
    List<StoreEntity> getListById(@NonNull String storeId);

    @Query("DELETE FROM stores")
    void deleteAll();
}
