package com.aicouncil.app.data.local;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Room mapping for the existing local_payload SQLite schema. */
@Entity(tableName = "local_payload")
public final class LocalPayloadEntity {
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "payload_key")
    public final String payloadKey;

    @NonNull
    @ColumnInfo(name = "payload_value")
    public final String payloadValue;

    @ColumnInfo(name = "updated_at")
    public final long updatedAt;

    public LocalPayloadEntity(@NonNull String payloadKey,
                              @NonNull String payloadValue,
                              long updatedAt) {
        this.payloadKey = payloadKey;
        this.payloadValue = payloadValue;
        this.updatedAt = updatedAt;
    }
}
