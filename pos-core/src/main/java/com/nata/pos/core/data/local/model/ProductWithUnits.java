package com.nata.pos.core.data.local.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nata.pos.core.data.local.entity.ProductEntity;
import com.nata.pos.core.data.local.entity.ProductUnitEntity;
import com.nata.pos.core.util.UnitConverter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Gabungan entitas {@link ProductEntity} beserta seluruh multi-satuannya. */
public final class ProductWithUnits {
    @NonNull
    public final ProductEntity product;
    @NonNull
    public final List<ProductUnitEntity> units;

    public ProductWithUnits(
            @NonNull ProductEntity product,
            @NonNull List<ProductUnitEntity> units) {
        this.product = product;
        this.units = Collections.unmodifiableList(new ArrayList<>(units));
    }

    @Nullable
    public ProductUnitEntity getBaseUnitEntry() {
        for (ProductUnitEntity unit : units) {
            if (unit.isBase) return unit;
        }
        return units.isEmpty() ? null : units.get(0);
    }

    @Nullable
    public ProductUnitEntity findUnitByConversion(int conversionQty) {
        for (ProductUnitEntity unit : units) {
            if (unit.conversionQty == conversionQty) return unit;
        }
        return null;
    }

    public boolean isBulkQuarterKg() {
        return UnitConverter.isBulkQuarterBaseUnit(product.baseUnit)
                && findUnitByConversion(4) != null;
    }

    @NonNull
    public String getFormattedStockCompact() {
        if (isBulkQuarterKg()) {
            return UnitConverter.formatQuarterKgWeight(product.stockQty);
        }
        return product.stockQty + " " + product.baseUnit.toLowerCase(Locale.ROOT);
    }

    @NonNull
    public String getFormattedMinStock() {
        if (isBulkQuarterKg()) {
            return UnitConverter.formatQuarterKgWeight(product.minStock);
        }
        return product.minStock + " " + product.baseUnit.toLowerCase(Locale.ROOT);
    }

    @NonNull
    public String getFormattedStockBreakdown() {
        List<UnitConverter.UnitSpec> specs = new ArrayList<>(units.size());
        for (ProductUnitEntity u : units) {
            specs.add(new UnitConverter.UnitSpec(u.unitName, u.conversionQty, u.unitPrice, u.isBase));
        }
        return UnitConverter.formatStockBreakdown(product.stockQty, product.baseUnit, specs);
    }
}
