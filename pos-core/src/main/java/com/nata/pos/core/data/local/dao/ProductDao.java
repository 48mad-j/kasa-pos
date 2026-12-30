package com.nata.pos.core.data.local.dao;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.RawQuery;
import androidx.room.Update;
import androidx.sqlite.db.SimpleSQLiteQuery;
import androidx.sqlite.db.SupportSQLiteQuery;

import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.data.local.model.ProductWithUnits;
import com.nata.pos.core.util.ChunkedQuery;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DAO Katalog Produk, Multi-Satuan, Soft-Delete, dan Pencarian FTS4 ({@code < 100ms}).
 */
@Dao
public abstract class ProductDao {
    private static final Pattern FTS_TOKEN_PATTERN = Pattern.compile("[\\p{L}\\p{N}]+");

    /**
     * Mengonversi input pengguna menjadi ekspresi {@code MATCH} FTS4 yang aman dari
     * karakter spesial/injeksi (seluruh token di-lowercase agar operator {@code AND/OR/NOT/NEAR}
     * tidak pernah dieksekusi sebagai operator) dan mendukung pencarian awalan ({@code *}).
     */
    @NonNull
    public static String buildFtsMatchQuery(@Nullable String rawQuery) {
        if (rawQuery == null || rawQuery.trim().isEmpty()) {
            return "";
        }
        Matcher matcher = FTS_TOKEN_PATTERN.matcher(rawQuery.trim());
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String token = matcher.group().toLowerCase(Locale.ROOT);
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(token).append('*');
        }
        return sb.toString();
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    public abstract void insertProduct(@NonNull ProductEntity product);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    public abstract void insertProducts(@NonNull List<ProductEntity> products);

    @Update
    public abstract void updateProduct(@NonNull ProductEntity product);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    public abstract void insertUnit(@NonNull ProductUnitEntity unit);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    public abstract void insertUnits(@NonNull List<ProductUnitEntity> units);

    @Query("DELETE FROM product_units WHERE product_id = :productId")
    public abstract void deleteUnitsForProduct(@NonNull String productId);

    @Nullable
    @Query("SELECT * FROM products WHERE product_id = :productId LIMIT 1")
    public abstract ProductEntity getProductById(@NonNull String productId);

    @Nullable
    @Query("SELECT * FROM products WHERE product_id = :productId AND store_id = :storeId LIMIT 1")
    public abstract ProductEntity getProductByIdAndStore(@NonNull String productId, @NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM products WHERE store_id = :storeId ORDER BY name ASC")
    public abstract List<ProductEntity> getAllProductsForStore(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM products WHERE store_id = :storeId AND is_archived = 0 ORDER BY name ASC")
    public abstract List<ProductEntity> getActiveProducts(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM products WHERE store_id = :storeId AND is_archived = 0 ORDER BY name ASC LIMIT :limit")
    public abstract List<ProductEntity> getActiveProductsLimited(@NonNull String storeId, int limit);

    @NonNull
    @Query("SELECT * FROM products WHERE store_id = :storeId AND is_archived = 0 ORDER BY name ASC")
    public abstract LiveData<List<ProductEntity>> watchActiveProducts(@NonNull String storeId);

    @NonNull
    @Query("SELECT * FROM products WHERE product_id IN (:productIds)")
    public abstract List<ProductEntity> getProductsByIds(@NonNull List<String> productIds);

    @Nullable
    @Query("SELECT * FROM products WHERE store_id = :storeId AND barcode = :barcode AND is_archived = 0 LIMIT 1")
    public abstract ProductEntity findByBarcodeExact(@NonNull String storeId, @NonNull String barcode);

    @NonNull
    @Query("SELECT * FROM product_units WHERE product_id = :productId ORDER BY conversion_qty ASC")
    public abstract List<ProductUnitEntity> getUnitsForProduct(@NonNull String productId);

    @NonNull
    @Query("SELECT * FROM product_units WHERE product_id IN (:productIds) ORDER BY conversion_qty ASC")
    public abstract List<ProductUnitEntity> getUnitsForProducts(@NonNull List<String> productIds);

    @Query("UPDATE products SET stock_qty = :newStock, sync_status = :syncStatus, updated_at = :updatedAt WHERE product_id = :productId")
    public abstract void updateStock(@NonNull String productId, int newStock, @NonNull String syncStatus, @NonNull String updatedAt);

    @Query("UPDATE products SET is_archived = 1, archived_at = :nowIso, sync_status = :syncStatus, updated_at = :nowIso WHERE product_id = :productId AND store_id = :storeId")
    public abstract void archiveProduct(@NonNull String storeId, @NonNull String productId, @NonNull String syncStatus, @NonNull String nowIso);

    @Query("UPDATE products SET is_archived = 0, archived_at = NULL, sync_status = :syncStatus, updated_at = :nowIso WHERE product_id = :productId AND store_id = :storeId")
    public abstract void restoreProduct(@NonNull String storeId, @NonNull String productId, @NonNull String syncStatus, @NonNull String nowIso);

    @RawQuery(observedEntities = ProductEntity.class)
    protected abstract List<ProductEntity> searchProductsFtsRaw(@NonNull SupportSQLiteQuery query);

    @Query("SELECT COUNT(*) FROM products WHERE store_id = :storeId AND is_archived = 0 AND stock_qty <= min_stock")
    public abstract int countLowStockProducts(@NonNull String storeId);

    @Query("DELETE FROM product_units")
    public abstract void deleteAllUnits();

    @Query("DELETE FROM products")
    public abstract void deleteAllProducts();

    @Nullable
    public ProductEntity findByBarcode(@NonNull String storeId, @Nullable String barcode) {
        if (barcode == null || barcode.trim().isEmpty()) return null;
        return findByBarcodeExact(storeId, barcode.trim());
    }

    public List<ProductWithUnits> activeCatalog(@NonNull String storeId) {
        return attachUnits(getActiveProducts(storeId));
    }

    @NonNull
    public List<ProductEntity> searchProductsFts(
            @NonNull String storeId,
            @Nullable String rawQuery,
            int limit) {
        if (rawQuery == null || rawQuery.trim().isEmpty()) {
            return getActiveProductsLimited(storeId, limit);
        }
        String ftsQuery = buildFtsMatchQuery(rawQuery);
        if (ftsQuery.isEmpty()) {
            return Collections.emptyList();
        }
        String term = rawQuery.trim().toLowerCase(Locale.ROOT);
        String sql = "SELECT p.* FROM products p "
                + "WHERE p.store_id = ? AND p.is_archived = 0 AND ("
                + "p.rowid IN (SELECT docid FROM products_fts WHERE products_fts MATCH ?) "
                + "OR instr(lower(p.name), ?) > 0 OR instr(lower(p.category), ?) > 0 "
                + "OR instr(lower(p.barcode), ?) > 0) "
                + "ORDER BY CASE WHEN p.barcode = ? THEN 0 "
                + "WHEN instr(lower(p.name), ?) = 1 THEN 1 ELSE 2 END, p.name ASC LIMIT ?";
        return searchProductsFtsRaw(new SimpleSQLiteQuery(sql,
                new Object[]{storeId, ftsQuery, term, term, term, rawQuery.trim(), term, limit}));
    }

    @NonNull
    public List<ProductWithUnits> searchProductsWithUnitsFts(
            @NonNull String storeId,
            @Nullable String rawQuery,
            int limit) {
        List<ProductEntity> matched = searchProductsFts(storeId, rawQuery, limit);
        return attachUnits(matched);
    }

    @Nullable
    public ProductWithUnits getProductWithUnits(@NonNull String productId) {
        ProductEntity product = getProductById(productId);
        if (product == null) return null;
        List<ProductUnitEntity> units = getUnitsForProduct(productId);
        return new ProductWithUnits(product, units);
    }

    @NonNull
    public List<ProductWithUnits> attachUnits(@NonNull List<ProductEntity> products) {
        if (products.isEmpty()) return Collections.emptyList();
        List<String> ids = new ArrayList<>(products.size());
        for (ProductEntity p : products) {
            ids.add(p.productId);
        }
        List<ProductUnitEntity> allUnits = ChunkedQuery.fetchInChunks(ids, this::getUnitsForProducts);
        Map<String, List<ProductUnitEntity>> byProduct = new HashMap<>();
        for (ProductUnitEntity u : allUnits) {
            byProduct.computeIfAbsent(u.productId, k -> new ArrayList<>()).add(u);
        }
        List<ProductWithUnits> result = new ArrayList<>(products.size());
        for (ProductEntity p : products) {
            List<ProductUnitEntity> units = byProduct.getOrDefault(p.productId, Collections.emptyList());
            result.add(new ProductWithUnits(p, units));
        }
        return result;
    }
}
