package com.nata.pos.core.data.local.dao;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.nata.pos.core.data.local.entity.UserEntity;

import java.util.List;

@Dao
public interface UserDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insert(@NonNull UserEntity user);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertAll(@NonNull List<UserEntity> users);

    @Update
    void update(@NonNull UserEntity user);

    @Nullable
    @Query("SELECT * FROM users WHERE user_id = :userId LIMIT 1")
    UserEntity getById(@NonNull String userId);

    @NonNull
    @Query("SELECT * FROM users WHERE store_id = :storeId ORDER BY role DESC, full_name ASC")
    List<UserEntity> getAllForStore(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM users WHERE store_id = :storeId AND is_active = 1 ORDER BY role DESC, full_name ASC")
    List<UserEntity> getActiveForStore(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM users WHERE store_id = :storeId AND role = :role AND is_active = 1 ORDER BY full_name ASC")
    List<UserEntity> getActiveForStoreByRole(@NonNull String storeId, @NonNull String role);

    @Query("UPDATE users SET failed_attempts = 0, locked_until = NULL, device_id = :deviceId, last_login_at = :loginAtIso, updated_at = :loginAtIso WHERE user_id = :userId")
    void recordSuccessfulLogin(@NonNull String userId, @NonNull String deviceId, @NonNull String loginAtIso);

    @Query("UPDATE users SET failed_attempts = :failedAttempts, locked_until = :lockedUntilIso, updated_at = :updatedAtIso WHERE user_id = :userId")
    void recordFailedPinAttempt(@NonNull String userId, int failedAttempts, @Nullable String lockedUntilIso, @NonNull String updatedAtIso);

    @Query("UPDATE users SET pin_hash = :pinHash, pin_salt = :pinSalt, failed_attempts = 0, locked_until = NULL, updated_at = :updatedAtIso WHERE user_id = :userId")
    void updateUserPin(@NonNull String userId, @NonNull String pinHash, @NonNull String pinSalt, @NonNull String updatedAtIso);

    @Query("UPDATE users SET is_active = :isActive, updated_at = :updatedAtIso WHERE user_id = :userId AND role = 'KASIR'")
    void setCashierActive(@NonNull String userId, boolean isActive, @NonNull String updatedAtIso);

    @Query("UPDATE users SET is_active = :isActive, updated_at = :updatedAtIso WHERE store_id = :storeId AND user_id = :userId AND role = 'KASIR'")
    int setCashierActiveForStore(@NonNull String storeId, @NonNull String userId, boolean isActive, @NonNull String updatedAtIso);

    @Query("DELETE FROM users WHERE user_id = :userId AND role = 'KASIR'")
    void deleteCashierById(@NonNull String userId);

    @Query("DELETE FROM users WHERE store_id = :storeId AND user_id = :userId AND role = 'KASIR'")
    int deleteCashierForStore(@NonNull String storeId, @NonNull String userId);

    @Query("DELETE FROM users")
    void deleteAll();
}
