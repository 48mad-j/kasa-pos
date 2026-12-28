package com.nata.pos.core.data.local.dao;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.nata.pos.core.data.local.entity.TransactionEntity;
import com.nata.pos.core.data.local.entity.TransactionItemEntity;

import java.util.List;

@Dao
public interface TransactionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertTransaction(@NonNull TransactionEntity transaction);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertTransactions(@NonNull List<TransactionEntity> transactions);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    void insertItems(@NonNull List<TransactionItemEntity> items);

    @Nullable
    @Query("SELECT * FROM transactions WHERE trx_id = :trxId LIMIT 1")
    TransactionEntity getById(@NonNull String trxId);

    @NonNull
    @Query("SELECT * FROM transactions WHERE trx_id IN (:trxIds)")
    List<TransactionEntity> getByIds(@NonNull List<String> trxIds);

    @NonNull
    @Query("SELECT * FROM transactions WHERE store_id = :storeId ORDER BY trx_date DESC")
    List<TransactionEntity> getAllForStore(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM transactions WHERE store_id = :storeId AND status = :status ORDER BY trx_date DESC")
    List<TransactionEntity> getForStoreByStatus(@NonNull String storeId, @NonNull String status);

    @NonNull
    @Query("SELECT * FROM transactions WHERE store_id = :storeId AND trx_date >= :fromUtcIso ORDER BY trx_date DESC")
    List<TransactionEntity> getForStoreSince(@NonNull String storeId, @NonNull String fromUtcIso);

    @NonNull
    @Query("SELECT * FROM transactions WHERE store_id = :storeId AND trx_date >= :startUtcIso AND trx_date < :endUtcIso ORDER BY trx_date DESC")
    List<TransactionEntity> getForStoreBetween(
            @NonNull String storeId,
            @NonNull String startUtcIso,
            @NonNull String endUtcIso);

    /**
     * Query anti-overflow urutan struk berbasis rentang terindeks ({@code idx_trx_store_invoice_unique}):
     * bebas wildcard LIKE dan bebas full-store scan.
     */
    @Nullable
    @Query("SELECT invoice_no FROM transactions WHERE store_id = :storeId AND invoice_no >= :prefix AND invoice_no < :prefixEnd ORDER BY LENGTH(invoice_no) DESC, invoice_no DESC LIMIT 1")
    String findLastInvoiceNoInRange(
            @NonNull String storeId,
            @NonNull String prefix,
            @NonNull String prefixEnd);

    @NonNull
    @Query("SELECT invoice_no FROM transactions WHERE store_id = :storeId AND invoice_no >= :prefix AND invoice_no < :prefixEnd")
    List<String> findInvoiceNosInRange(
            @NonNull String storeId,
            @NonNull String prefix,
            @NonNull String prefixEnd);

    /**
     * Query kompatibilitas lama untuk pencarian awalan struk.
     */
    @Nullable
    @Query("SELECT invoice_no FROM transactions WHERE store_id = :storeId AND invoice_no LIKE :prefix || '%' ORDER BY LENGTH(invoice_no) DESC, invoice_no DESC LIMIT 1")
    String findLastInvoiceNoForPrefix(@NonNull String storeId, @NonNull String prefix);

    @Query("UPDATE transactions SET status = 'VOID', void_reason = :reason, void_by_user_id = :actorUserId, void_at = :nowIso, sync_status = :syncStatus, updated_at = :nowIso WHERE trx_id = :trxId")
    void markVoid(
            @NonNull String trxId,
            @NonNull String reason,
            @NonNull String actorUserId,
            @NonNull String nowIso,
            @NonNull String syncStatus);

    @NonNull
    @Query("SELECT * FROM transaction_items WHERE trx_id = :trxId")
    List<TransactionItemEntity> getItemsForTransaction(@NonNull String trxId);

    @NonNull
    @Query("SELECT * FROM transaction_items WHERE trx_id IN (:trxIds)")
    List<TransactionItemEntity> getItemsForTransactions(@NonNull List<String> trxIds);

    @Query("SELECT COUNT(*) FROM transactions WHERE cashier_id = :userId OR void_by_user_id = :userId")
    int countByUserInvolvement(@NonNull String userId);

    @Query("DELETE FROM transaction_items")
    void deleteAllItems();

    @Query("DELETE FROM transactions")
    void deleteAllTransactions();
}
