package pi;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Parallel version using a fixed thread pool, Callable tasks and Futures.
 *
 * 1. Split the points into one chunk per thread.
 * 2. Each chunk is a Callable that counts its own hits in a local variable and returns it.
 * 3. Add up future.get() from every task.
 *
 * The tasks share nothing, so no locks or synchronized blocks are needed.
 */
public class ParallelPiEstimator implements PiEstimator {

    @Override
    public long countInside(SimulationConfig config) {
        int threads = config.numThreads();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            // 1. create and submit one task per chunk
            List<Future<Long>> futures = new ArrayList<>();
            for (long chunk : splitPoints(config.totalPoints(), threads)) {
                Callable<Long> task = () -> countChunk(chunk);
                futures.add(pool.submit(task));
            }

            // 2. collect the results (get() waits until that task is finished)
            long inside = 0;
            for (Future<Long> future : futures) {
                inside += future.get();
            }
            return inside;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Parallel estimation was interrupted.", e);
        } catch (ExecutionException e) {
            throw new RuntimeException("A worker task failed.", e.getCause());
        } finally {
            pool.shutdownNow();
        }
    }

    /** Work done by one task. ThreadLocalRandom gives each thread its own generator (no contention). */
    private static long countChunk(long points) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        long inside = 0;
        for (long i = 0; i < points; i++) {
            double x = random.nextDouble();
            double y = random.nextDouble();
            if (x * x + y * y <= 1.0) {
                inside++;
            }
        }
        return inside;
    }

    /**
     * Splits total into parts chunks whose sizes differ by at most 1 and add up to exactly total.
     * Example: 10 points, 3 threads -> [4, 3, 3].
     */
    static long[] splitPoints(long total, int parts) {
        long[] chunks = new long[parts];
        long base = total / parts;
        long remainder = total % parts;
        for (int i = 0; i < parts; i++) {
            chunks[i] = base + (i < remainder ? 1 : 0);
        }
        return chunks;
    }
}
