package com.aicouncil.app.data.local;

import androidx.room.Database;
import androidx.room.RoomDatabase;

/**
 * Version 1 deliberately matches the historic local_payload table. Existing
 * databases can be opened by Room without dropping history or project JSON.
 */
@Database(entities = {LocalPayloadEntity.class}, version = 1, exportSchema = false)
public abstract class LocalCouncilDatabase extends RoomDatabase {
    public abstract LocalPayloadDao localPayloadDao();
}
