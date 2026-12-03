package pi;

/**
 * Common interface for the sequential and the parallel estimator.
 *
 * Idea: throw random points (x, y) into the unit square. The quarter circle x^2 + y^2 <= 1
 * covers pi/4 of the square, so pi is about 4 * (points inside) / (total points).
 */
public interface PiEstimator {

    /** Counts how many of the random points land inside the quarter circle. */
    long countInside(SimulationConfig config);

    /** Turns the count into an estimate of pi. */
    default double estimatePi(SimulationConfig config) {
        return 4.0 * countInside(config) / config.totalPoints();
    }
}
