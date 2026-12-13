package com.aicouncil.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;

/** Regression tests for opening the pre-Room SQLite schema without losing saved content. */
@RunWith(AndroidJUnit4.class)
public class LocalDataStoreRoomTest {
    @Test
    public void opensLegacyPayloadTableAndKeepsHistory() {
        Context context = ApplicationProvider.getApplicationContext();
        String databaseName = "aicouncil-legacy-room-test.db";
        context.deleteDatabase(databaseName);

        SQLiteDatabase legacy = context.openOrCreateDatabase(databaseName, Context.MODE_PRIVATE, null);
        legacy.execSQL("CREATE TABLE local_payload (payload_key TEXT PRIMARY KEY NOT NULL, "
                + "payload_value TEXT NOT NULL, updated_at INTEGER NOT NULL)");
        legacy.execSQL("INSERT INTO local_payload(payload_key,payload_value,updated_at) "
                + "VALUES('history','[{\"task\":\"legacy\"}]',1)");
        legacy.close();

        LocalDataStore store = new LocalDataStore(context, databaseName);
        assertEquals("[{\"task\":\"legacy\"}]", store.getString("history", "[]"));
        store.putString("projects", "[{\"name\":\"saved\"}]");
        store.flush();
        store.close();

        LocalDataStore reopened = new LocalDataStore(context, databaseName);
        assertEquals("[{\"task\":\"legacy\"}]", reopened.getString("history", "[]"));
        assertEquals("[{\"name\":\"saved\"}]", reopened.getString("projects", "[]"));
        reopened.close();
        context.deleteDatabase(databaseName);
    }

    @Test
    public void migrationCopiesOnlyAllowlistedNonSecretPreferences() {
        Context context = ApplicationProvider.getApplicationContext();
        String databaseName = "aicouncil-prefs-room-test.db";
        context.deleteDatabase(databaseName);
        SharedPreferences prefs = context.getSharedPreferences("room-migration-test", Context.MODE_PRIVATE);
        prefs.edit().clear()
                .putString("history", "[{\"task\":\"from prefs\"}]")
                .putString("projects", "[]")
                .putString("apiKey0", "must-not-copy")
                .putString("token", "must-not-copy")
                .putInt("draftMode", 2)
                .commit();

        LocalDataStore store = new LocalDataStore(context, databaseName);
        store.migrateLegacy(prefs);
        assertEquals("[{\"task\":\"from prefs\"}]", store.getString("history", "[]"));
        assertEquals("2", store.getString("draftMode", "0"));
        assertEquals("fallback", store.getString("apiKey0", "fallback"));
        assertEquals("fallback", store.getString("token", "fallback"));
        store.flush();
        store.close();
        context.deleteDatabase(databaseName);
        prefs.edit().clear().commit();
    }
}
