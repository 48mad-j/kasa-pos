package com.nata.pos.core.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Tabel 2: {@code users} — Akun Master & Kasir dengan PIN 4 digit salted SHA-256 & lockout.
 */
@Entity(
        tableName = "users",
        foreignKeys = {
            @ForeignKey(
                    entity = StoreEntity.class,
                    parentColumns = "store_id",
                    childColumns = "store_id",
                    onDelete = ForeignKey.RESTRICT)
        },
        indices = {
            @Index(name = "idx_users_store_role", value = {"store_id", "role", "is_active"})
        })
public class UserEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "user_id")
    public String userId = "";

    @NonNull
    @ColumnInfo(name = "store_id")
    public String storeId = "";

    @NonNull
    @ColumnInfo(name = "full_name")
    public String fullName = "";

    @NonNull
    @ColumnInfo(name = "role")
    public String role = "";

    @NonNull
    @ColumnInfo(name = "pin_hash")
    public String pinHash = "";

    @NonNull
    @ColumnInfo(name = "pin_salt")
    public String pinSalt = "";

    @ColumnInfo(name = "is_active")
    public boolean isActive = true;

    @ColumnInfo(name = "failed_attempts")
    public int failedAttempts = 0;

    @Nullable
    @ColumnInfo(name = "locked_until")
    public String lockedUntil;

    @Nullable
    @ColumnInfo(name = "device_id")
    public String deviceId;

    @Nullable
    @ColumnInfo(name = "last_login_at")
    public String lastLoginAt;

    @NonNull
    @ColumnInfo(name = "updated_at")
    public String updatedAt = "";

    public UserEntity() {}

    @Ignore
    public UserEntity(
            @NonNull String userId,
            @NonNull String storeId,
            @NonNull String fullName,
            @NonNull String role,
            @NonNull String pinHash,
            @NonNull String pinSalt) {
        this.userId = userId;
        this.storeId = storeId;
        this.fullName = fullName;
        this.role = role;
        this.pinHash = pinHash;
        this.pinSalt = pinSalt;
    }
}
