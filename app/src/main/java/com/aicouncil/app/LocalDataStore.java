package com.aicouncil.app;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import com.aicouncil.app.data.local.LocalCouncilDatabase;
import com.aicouncil.app.data.local.LocalPayloadDao;
import com.aicouncil.app.data.local.LocalPayloadEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Compatibility repository for task drafts, history and projects.
 * The historical database filename/table/JSON payload contract are preserved.
 * Reads use an in-memory snapshot; Room writes are serialized off the main thread.
 * API credentials remain exclusively in encrypted SharedPreferences.
 */
public final class LocalDataStore implements AutoCloseable {
    public static final String DB_NAME = "aicouncil_local_data.db";
    private static final String MIGRATION_KEY = "__shared_preferences_migration_v1";
    private static final String[] LEGACY_KEYS = {
            "history", "projects", "draftPrompt", "draftFollowUp", "draftMode"
    };

    private final LocalCouncilDatabase database;
    private final LocalPayloadDao dao;
    private final ExecutorService storage = AppExecutors.storage();
    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private volatile RuntimeException writeFailure;

    public LocalDataStore(Context context) {
        this(context, DB_NAME);
    }

    /** Database-name override supports isolated legacy-schema instrumentation tests. */
    public LocalDataStore(Context context, String databaseName) {
        database = Room.databaseBuilder(
                context.getApplicationContext(),
                LocalCouncilDatabase.class,
                databaseName
        ).setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING).build();
        dao = database.localPayloadDao();
        List<LocalPayloadEntity> existing = awaitIo(new Callable<List<LocalPayloadEntity>>() {
            @Override public List<LocalPayloadEntity> call() {
                return dao.getAll();
            }
        });
        for (LocalPayloadEntity row : existing) {
            cache.put(row.payloadKey, row.payloadValue);
        }
    }

    /**
     * One-time migration from legacy preferences. Only a strict allow-list of
     * non-secret data is copied; API keys, endpoint URLs and tokens are excluded.
     */
    public synchronized void migrateLegacy(final SharedPreferences legacy) {
        if (legacy == null || "1".equals(cache.get(MIGRATION_KEY))) return;
        final List<LocalPayloadEntity> additions = new ArrayList<>();
        for (String key : LEGACY_KEYS) {
            if (!cache.containsKey(key) && legacy.contains(key)) {
                String value;
                if ("draftMode".equals(key)) {
                    try {
                        value = String.valueOf(legacy.getInt(key, 0));
                    } catch (ClassCastException wrongType) {
                        value = legacy.getString(key, "0");
                    }
                } else {
                    value = legacy.getString(key, "");
                }
                additions.add(new LocalPayloadEntity(key, value == null ? "" : value, System.currentTimeMillis()));
            }
        }
        additions.add(new LocalPayloadEntity(MIGRATION_KEY, "1", System.currentTimeMillis()));
        awaitIo(new Callable<Void>() {
            @Override public Void call() {
                dao.upsertAll(additions);
                return null;
            }
        });
        for (LocalPayloadEntity row : additions) {
            cache.put(row.payloadKey, row.payloadValue);
        }
    }

    public String getString(String key, String fallback) {
        String value = cache.get(key);
        return value == null ? fallback : value;
    }

    public int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(getString(key, String.valueOf(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public void putString(final String key, final String value) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        final String safeValue = value == null ? "" : value;
        cache.put(key, safeValue);
        storage.execute(new Runnable() {
            @Override public void run() {
                try {
                    dao.upsert(new LocalPayloadEntity(key, safeValue, System.currentTimeMillis()));
                } catch (RuntimeException failure) {
                    writeFailure = failure;
                }
            }
        });
    }

    /** Waits until all queued writes are durable; used by tests and explicit shutdown. */
    public void flush() {
        awaitIo(new Callable<Void>() {
            @Override public Void call() {
                RuntimeException failure = writeFailure;
                writeFailure = null;
                if (failure != null) throw failure;
                return null;
            }
        });
    }

    private <T> T awaitIo(Callable<T> operation) {
        Future<T> future = storage.submit(operation);
        try {
            return future.get(15, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Local database operation interrupted", interrupted);
        } catch (Exception failure) {
            future.cancel(true);
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            throw new IllegalStateException("Local database operation failed", cause);
        }
    }

    @Override public void close() {
        try {
            flush();
        } finally {
            storage.shutdown();
            database.close();
        }
    }
}
