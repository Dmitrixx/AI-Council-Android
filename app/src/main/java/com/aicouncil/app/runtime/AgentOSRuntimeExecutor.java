package com.aicouncil.app.runtime;

import android.util.Log;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Serial background lane for durable AgentOS state changes initiated by UI lifecycles. */
public final class AgentOSRuntimeExecutor {
    private static final String TAG = "AgentOSRuntime";
    private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(
            1, 1, 30L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(256),
            new ThreadFactory() {
                private final AtomicInteger sequence = new AtomicInteger(1);
                @Override public Thread newThread(Runnable task) {
                    Thread thread = new Thread(task, "agentos-runtime-" + sequence.getAndIncrement());
                    thread.setDaemon(true);
                    return thread;
                }
            },
            new ThreadPoolExecutor.AbortPolicy()
    );

    private AgentOSRuntimeExecutor() { }

    public static boolean submit(Runnable task) {
        if (task == null) return false;
        try {
            EXECUTOR.execute(task);
            return true;
        } catch (RuntimeException rejected) {
            Log.e(TAG, "Runtime state task rejected", rejected);
            return false;
        }
    }
}
