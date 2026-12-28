package com.nata.pos.core.data.local.dao;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.nata.pos.core.data.local.entity.KasbonPaymentEntity;
import com.nata.pos.core.data.local.entity.KasbonRecordEntity;

import java.util.List;

@Dao
public interface KasbonDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertRecord(@NonNull KasbonRecordEntity record);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertRecords(@NonNull List<KasbonRecordEntity> records);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertPayment(@NonNull KasbonPaymentEntity payment);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertPayments(@NonNull List<KasbonPaymentEntity> payments);

    @Nullable
    @Query("SELECT * FROM kasbon_records WHERE kasbon_id = :kasbonId AND store_id = :storeId LIMIT 1")
    KasbonRecordEntity getByIdAndStore(@NonNull String kasbonId, @NonNull String storeId);

    @Nullable
    @Query("SELECT * FROM kasbon_records WHERE trx_id = :trxId LIMIT 1")
    KasbonRecordEntity getByTrxId(@NonNull String trxId);

    @NonNull
    @Query("SELECT * FROM kasbon_records WHERE trx_id IN (:trxIds)")
    List<KasbonRecordEntity> getByTrxIds(@NonNull List<String> trxIds);

    @NonNull
    @Query("SELECT * FROM kasbon_records WHERE store_id = :storeId ORDER BY status ASC, updated_at DESC")
    List<KasbonRecordEntity> getAllForStore(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM kasbon_records WHERE store_id = :storeId AND status != 'VOID' ORDER BY status ASC, updated_at DESC")
    List<KasbonRecordEntity> getNonVoidForStore(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM kasbon_records WHERE store_id = :storeId AND status = 'BELUM_LUNAS' ORDER BY updated_at DESC")
    List<KasbonRecordEntity> getUnpaidForStore(@NonNull String storeId);

    @Query("UPDATE kasbon_records SET paid_debt = :newPaidDebt, status = :newStatus, sync_status = :syncStatus, updated_at = :nowIso WHERE kasbon_id = :kasbonId")
    void updatePaymentProgress(
            @NonNull String kasbonId,
            long newPaidDebt,
            @NonNull String newStatus,
            @NonNull String syncStatus,
            @NonNull String nowIso);

    @Query("UPDATE kasbon_records SET status = 'VOID', sync_status = :syncStatus, updated_at = :nowIso WHERE kasbon_id = :kasbonId")
    void markVoid(@NonNull String kasbonId, @NonNull String syncStatus, @NonNull String nowIso);

    @NonNull
    @Query("SELECT * FROM kasbon_payments WHERE store_id = :storeId ORDER BY paid_at DESC")
    List<KasbonPaymentEntity> getAllPaymentsForStore(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM kasbon_payments WHERE kasbon_id IN (:kasbonIds) ORDER BY paid_at DESC")
    List<KasbonPaymentEntity> getPaymentsForKasbons(@NonNull List<String> kasbonIds);

    @Query("SELECT COUNT(*) FROM kasbon_payments WHERE received_by_user_id = :userId")
    int countPaymentsReceivedByUser(@NonNull String userId);

    @Query("DELETE FROM kasbon_payments")
    void deleteAllPayments();

    @Query("DELETE FROM kasbon_records")
    void deleteAllRecords();
}
