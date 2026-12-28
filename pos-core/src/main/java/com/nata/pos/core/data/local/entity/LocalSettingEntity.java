package com.nata.pos.core.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

/**
 * Tabel 11: {@code local_settings} — Konfigurasi khusus perangkat (device_id,
 * pertanyaan pemulihan PIN, printer tersimpan, toggle logo struk).
 */
@Entity(tableName = "local_settings")
public class LocalSettingEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "setting_key")
    public String settingKey = "";

    @NonNull
    @ColumnInfo(name = "setting_value")
    public String settingValue = "";

    @NonNull
    @ColumnInfo(name = "updated_at")
    public String updatedAt = "";

    public LocalSettingEntity() {}

    @Ignore
    public LocalSettingEntity(
            @NonNull String settingKey,
            @NonNull String settingValue,
            @NonNull String updatedAt) {
        this.settingKey = settingKey;
        this.settingValue = settingValue;
        this.updatedAt = updatedAt;
    }
}
