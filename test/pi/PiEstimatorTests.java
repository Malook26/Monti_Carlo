package pi;

/**
 * Simple automated tests (no libraries needed). Run: java -cp out pi.PiEstimatorTests
 *
 * The estimate is random, so we cannot test for an exact value. Instead we check that it is
 * within 5 standard errors of pi: a correct program fails that less than once in a million runs,
 * while a real bug (lost or double-counted points) fails it every time.
 */
public class PiEstimatorTests {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        test("invalid settings are rejected", () -> {
            expectError(() -> new SimulationConfig(0, 4));
            expectError(() -> new SimulationConfig(1000, 0));
        });

        test("points are split exactly (sizes differ by at most 1)", () -> {
            long[] chunks = ParallelPiEstimator.splitPoints(1_000_003, 7);
            long sum = 0;
            long min = Long.MAX_VALUE;
            long max = 0;
            for (long c : chunks) {
                sum += c;
                min = Math.min(min, c);
                max = Math.max(max, c);
            }
            check(sum == 1_000_003, "chunks add up to " + sum);
            check(max - min <= 1, "chunk sizes differ by " + (max - min));
        });

        test("sequential estimate is within 5 standard errors of pi", () ->
                checkClose(new SequentialPiEstimator().estimatePi(new SimulationConfig(2_000_000, 1)), 2_000_000));

        test("parallel estimate is within 5 standard errors of pi", () ->
                checkClose(new ParallelPiEstimator().estimatePi(new SimulationConfig(2_000_000, 8)), 2_000_000));

        test("parallel works when N does not divide evenly and when threads > N", () -> {
            checkClose(new ParallelPiEstimator().estimatePi(new SimulationConfig(1_000_003, 7)), 1_000_003);
            long inside = new ParallelPiEstimator().countInside(new SimulationConfig(5, 16));
            check(inside >= 0 && inside <= 5, "inside count " + inside + " for 5 points");
        });

        test("sequential and parallel agree", () -> {
            SimulationConfig config = new SimulationConfig(4_000_000, 8);
            double seq = new SequentialPiEstimator().estimatePi(config);
            double par = new ParallelPiEstimator().estimatePi(config);
            double allowed = 5 * Math.sqrt(2) * PiExperimentRunner.expectedError(config.totalPoints());
            check(Math.abs(seq - par) < allowed, "difference " + Math.abs(seq - par) + " > " + allowed);
        });

        System.out.printf("%n%d passed, %d failed%n", passed, failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void checkClose(double pi, long n) {
        double allowed = 5 * PiExperimentRunner.expectedError(n);
        check(Math.abs(pi - Math.PI) < allowed, "estimate " + pi + " is more than " + allowed + " from pi");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void expectError(Runnable code) {
        try {
            code.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("expected IllegalArgumentException");
    }

    private static void test(String name, Runnable body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS  " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("FAIL  " + name + ": " + t.getMessage());
        }
    }
}
