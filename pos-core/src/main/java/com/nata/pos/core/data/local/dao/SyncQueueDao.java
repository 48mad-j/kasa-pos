package com.nata.pos.core.data.local.dao;

import androidx.annotation.NonNull;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.nata.pos.core.data.local.entity.SyncQueueEntity;

import java.util.List;

@Dao
public interface SyncQueueDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insert(@NonNull SyncQueueEntity entry);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertAll(@NonNull List<SyncQueueEntity> entries);

    @NonNull
    @Query("SELECT * FROM sync_queue ORDER BY created_at ASC, queue_id ASC")
    List<SyncQueueEntity> getAllFifo();

    @Query("DELETE FROM sync_queue WHERE queue_id = :queueId")
    void deleteById(@NonNull String queueId);

    @Query("DELETE FROM sync_queue")
    void deleteAll();
}
