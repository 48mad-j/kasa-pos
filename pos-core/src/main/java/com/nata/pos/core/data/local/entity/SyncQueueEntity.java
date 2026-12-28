package com.nata.pos.core.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.nata.pos.core.constants.PosConstants;

/**
 * Tabel 10: {@code sync_queue} — Antrean outbox offline-first (siap jika suatu saat
 * mendukung sinkronisasi multi-perangkat / Cloud).
 */
@Entity(
        tableName = "sync_queue",
        indices = {
            @Index(name = "idx_sync_queue_fifo", value = {"created_at", "status"})
        })
public class SyncQueueEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "queue_id")
    public String queueId = "";

    @NonNull
    @ColumnInfo(name = "entity_type")
    public String entityType = "";

    @NonNull
    @ColumnInfo(name = "entity_id")
    public String entityId = "";

    @NonNull
    @ColumnInfo(name = "operation")
    public String operation = "";

    @NonNull
    @ColumnInfo(name = "payload_json")
    public String payloadJson = "";

    @ColumnInfo(name = "retry_count")
    public int retryCount = 0;

    @Nullable
    @ColumnInfo(name = "last_error")
    public String lastError;

    @NonNull
    @ColumnInfo(name = "status")
    public String status = PosConstants.SyncQueueStatus.PENDING;

    @NonNull
    @ColumnInfo(name = "created_at")
    public String createdAt = "";

    public SyncQueueEntity() {}

    @Ignore
    public SyncQueueEntity(
            @NonNull String queueId,
            @NonNull String entityType,
            @NonNull String entityId,
            @NonNull String operation,
            @NonNull String payloadJson) {
        this.queueId = queueId;
        this.entityType = entityType;
        this.entityId = entityId;
        this.operation = operation;
        this.payloadJson = payloadJson;
    }
}
