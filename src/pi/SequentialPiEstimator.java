package pi;

import java.util.concurrent.ThreadLocalRandom;

/** Baseline: one thread throws all the points. The thread count in the config is ignored. */
public class SequentialPiEstimator implements PiEstimator {

    @Override
    public long countInside(SimulationConfig config) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        long inside = 0;
        for (long i = 0; i < config.totalPoints(); i++) {
            double x = random.nextDouble();
            double y = random.nextDouble();
            if (x * x + y * y <= 1.0) {
                inside++;
            }
        }
        return inside;
    }
}
