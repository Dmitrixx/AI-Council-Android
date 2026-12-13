package com.aicouncil.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/** Verifies serial file IO ordering and executor thread isolation. */
public final class AppExecutorsSmokeTest {
    public static void main(String[] args) throws Exception {
        ExecutorService io = AppExecutors.io();
        List<Integer> order = Collections.synchronizedList(new ArrayList<Integer>());
        List<String> threadNames = Collections.synchronizedList(new ArrayList<String>());
        CountDownLatch done = new CountDownLatch(3);
        for (int i = 0; i < 3; i++) {
            final int value = i;
            io.execute(() -> {
                order.add(value);
                threadNames.add(Thread.currentThread().getName());
                done.countDown();
            });
        }
        check(done.await(3, TimeUnit.SECONDS), "all serial IO tasks complete");
        check(order.equals(java.util.Arrays.asList(0, 1, 2)), "file IO tasks preserve FIFO ordering");
        check(!threadNames.isEmpty() && threadNames.stream().allMatch(n -> n.startsWith("aicouncil-io-")),
                "IO runs on the dedicated named executor");
        io.shutdownNow();
        check(io.awaitTermination(3, TimeUnit.SECONDS), "IO executor shuts down");
        System.out.println("AppExecutorsSmokeTest: 4/4 passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        System.out.println("PASS: " + message);
    }
}
