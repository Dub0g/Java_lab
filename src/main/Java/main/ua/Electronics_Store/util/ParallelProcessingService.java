package main.ua.Electronics_Store.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Helpers for executing work in parallel and measuring execution time.
 */
public class ParallelProcessingService {

    private static final Logger logger = Logger.getLogger(ParallelProcessingService.class.getName());

    public static record TimedResult<T>(T value, long millis) {}

    public static long timeRunnable(Runnable r) {
        long start = System.currentTimeMillis();
        try {
            r.run();
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error during timed runnable", e);
            throw e;
        }
        return System.currentTimeMillis() - start;
    }

    public static <T> TimedResult<T> timeSupplier(Supplier<T> s) {
        long start = System.currentTimeMillis();
        T val;
        try {
            val = s.get();
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Error during timed supplier", e);
            throw e;
        }
        long elapsed = System.currentTimeMillis() - start;
        return new TimedResult<>(val, elapsed);
    }

    public static <T> List<T> runWithExecutor(List<Callable<T>> tasks, int threads) {
        Objects.requireNonNull(tasks);
        ExecutorService service = Executors.newFixedThreadPool(Math.max(1, threads));
        try {
            List<Future<T>> futures = service.invokeAll(tasks);
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                try {
                    results.add(f.get());
                } catch (ExecutionException ee) {
                    logger.log(Level.SEVERE, "Task failed", ee.getCause());
                }
            }
            return results;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while executing tasks", e);
        } finally {
            service.shutdownNow();
        }
    }

    public static <T,R> CompletableFuture<R> runWithCompletableFutures(Collection<T> items,
                                                                        Function<T, R> processor,
                                                                        int parallelism) {
        ExecutorService service = Executors.newFixedThreadPool(Math.max(1, parallelism));

        try {
            List<CompletableFuture<R>> futures = new ArrayList<>();
            for (T item : items) {
                CompletableFuture<R> f = CompletableFuture.supplyAsync(() -> processor.apply(item), service)
                        .whenComplete((res, ex) -> {
                            if (ex != null) logger.log(Level.SEVERE, "Processing failed: " + ex.getMessage(), ex);
                        });
                futures.add(f);
            }

            return CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0]))
                    .thenApply(v -> {
                        List<R> collected = new ArrayList<>();
                        for (CompletableFuture<R> cf : futures) {
                            try {
                                collected.add(cf.join());
                            } catch (CompletionException ce) {
                                logger.log(Level.SEVERE, "CF join failed", ce.getCause());
                            }
                        }
                        //noinspection unchecked
                        return (R) collected;
                    })
                    .whenComplete((r, ex) -> service.shutdown());
        } catch (Exception e) {
            service.shutdownNow();
            throw e;
        }
    }
}
