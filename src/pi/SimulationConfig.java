package pi;

/**
 * The settings for one run: how many random points to throw and how many threads to use.
 * A record is immutable, so it is safe to share between threads.
 */
public record SimulationConfig(long totalPoints, int numThreads) {

    public SimulationConfig {
        if (totalPoints <= 0) {
            throw new IllegalArgumentException("Total points must be positive.");
        }
        if (numThreads <= 0) {
            throw new IllegalArgumentException("Number of threads must be positive.");
        }
    }
}
