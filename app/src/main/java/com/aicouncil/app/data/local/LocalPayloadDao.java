package com.aicouncil.app.data.local;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface LocalPayloadDao {
    @Query("SELECT * FROM local_payload ORDER BY updated_at ASC")
    List<LocalPayloadEntity> getAll();

    @Query("SELECT payload_value FROM local_payload WHERE payload_key = :key LIMIT 1")
    String getValue(String key);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(LocalPayloadEntity value);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertAll(List<LocalPayloadEntity> values);
}
