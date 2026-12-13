package com.aicouncil.app;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Named bounded executors for independent workloads. A slow model request or
 * search burst cannot consume the queue reserved for another feature.
 */
public final class AppExecutors {
    private AppExecutors() { }

    public static ExecutorService background() {
        return bounded("aicouncil-bg", 3, 48);
    }

    public static ExecutorService council() {
        return bounded("aicouncil-council", 4, 24);
    }

    public static ExecutorService search() {
        return bounded("aicouncil-search", 2, 24);
    }

    /** Serial file/import/export work; preserves the former single-thread ordering. */
    public static ExecutorService io() {
        return new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(128),
                namedFactory("aicouncil-io"),
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    /** Serial Room writes are isolated from all UI/network work. */
    public static ExecutorService storage() {
        return new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(256),
                namedFactory("aicouncil-storage"),
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    private static ExecutorService bounded(String name, int threads, int queuedTasks) {
        return new ThreadPoolExecutor(
                threads, threads, 30L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(queuedTasks),
                namedFactory(name),
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    private static ThreadFactory namedFactory(final String prefix) {
        final AtomicInteger sequence = new AtomicInteger(1);
        return new ThreadFactory() {
            @Override public Thread newThread(Runnable task) {
                Thread thread = new Thread(task, prefix + "-" + sequence.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            }
        };
    }
}
