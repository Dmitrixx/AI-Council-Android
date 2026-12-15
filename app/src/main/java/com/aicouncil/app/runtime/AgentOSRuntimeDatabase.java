package com.aicouncil.app.runtime;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * Separate AgentOS runtime database. The legacy history/projects database is not
 * altered; this keeps the 5.0 migration additive and reversible while the new
 * runtime schema evolves independently.
 */
@Database(
        entities = {
                AgentOSRunEntity.class,
                AgentOSRunStepEntity.class,
                AgentOSRuntimeEventEntity.class
        },
        version = 3,
        exportSchema = false
)
public abstract class AgentOSRuntimeDatabase extends RoomDatabase {
    public static final String DATABASE_NAME = "agentos_runtime_v1.db";
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE agentos_runs ADD COLUMN conversation_json TEXT NOT NULL DEFAULT ''");
        }
    };
    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE agentos_runs ADD COLUMN token_budget_spent INTEGER NOT NULL DEFAULT 0");
            database.execSQL("UPDATE agentos_runs SET token_budget = " + AgentOSRunBudgetPolicy.DEFAULT_TOTAL_OUTPUT_TOKENS + " WHERE token_budget <= 0");
        }
    };
    private static volatile AgentOSRuntimeDatabase instance;

    public abstract AgentOSRuntimeDao runtimeDao();

    public static AgentOSRuntimeDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AgentOSRuntimeDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                            context.getApplicationContext(),
                            AgentOSRuntimeDatabase.class,
                            DATABASE_NAME
                    ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build();
                }
            }
        }
        return instance;
    }

    /** Isolated database builder for instrumentation tests. */
    public static AgentOSRuntimeDatabase createForTests(Context context, String name) {
        return Room.databaseBuilder(
                context.getApplicationContext(),
                AgentOSRuntimeDatabase.class,
                name
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).allowMainThreadQueries().build();
    }
}
