package pi;

import java.util.Arrays;

import java.util.Locale;
import java.util.Scanner;

/**
 * Terminal mode: asks for points, threads and repetitions, runs both estimators, repeats until "2. No".
 *
 *   java -cp out pi.PiExperimentRunner
 *
 * Timing: warm-up rounds first (so the JIT compiles the loop), then the timed trials.
 * We report the median time and the median error because they ignore one-off unusual trials.
 */
public class PiExperimentRunner {


    private final PiEstimator sequential = new SequentialPiEstimator();
    private final PiEstimator parallel = new ParallelPiEstimator();

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        new PiExperimentRunner().runInteractive();
    }

    // ------------------------------------------------------------------ interactive mode

    private void runInteractive() {
        Scanner scanner = new Scanner(System.in);
        System.out.println("======================================");
        System.out.println("       MONTE CARLO PI ESTIMATOR");
        System.out.println("======================================");
        System.out.println("Your CPU has " + Runtime.getRuntime().availableProcessors() + " hardware threads.");

        boolean again = true;
        while (again) {
            long points = readPositiveLong(scanner, "Enter number of points: ");
            int threads = (int) readPositiveLong(scanner, "Enter number of threads: ");
            int repetitions = (int) readPositiveLong(scanner, "Enter number of repetitions: ");
            runOneExperiment(new SimulationConfig(points, threads), repetitions);
            again = askRunAgain(scanner);
        }
        System.out.println("Goodbye.");
    }

    private void runOneExperiment(SimulationConfig config, int repetitions) {
        System.out.println("\nPerforming warm-up...");
        warmUp(sequential, parallel, config.numThreads());
        System.out.println("Warm-up completed.\n");

        double[] seqTimes = new double[repetitions];
        double[] parTimes = new double[repetitions];
        double[] seqPis = new double[repetitions];
        double[] parPis = new double[repetitions];

        for (int i = 0; i < repetitions; i++) {
            long start = System.nanoTime();
            seqPis[i] = sequential.estimatePi(config);
            seqTimes[i] = (System.nanoTime() - start) / 1_000_000.0;

            start = System.nanoTime();
            parPis[i] = parallel.estimatePi(config);
            parTimes[i] = (System.nanoTime() - start) / 1_000_000.0;

            System.out.printf("Trial %d/%d%n", i + 1, repetitions);
            System.out.printf("Sequential | Pi: %.10f | Error: %.2e | Time: %10.3f ms%n",
                    seqPis[i], Math.abs(seqPis[i] - Math.PI), seqTimes[i]);
            System.out.printf("Parallel   | Pi: %.10f | Error: %.2e | Time: %10.3f ms%n",
                    parPis[i], Math.abs(parPis[i] - Math.PI), parTimes[i]);
            System.out.println("--------------------------------------");
        }

        double speedup = median(seqTimes) / median(parTimes);
        System.out.println("\n======================================");
        System.out.println("             FINAL RESULTS");
        System.out.println("======================================");
        System.out.printf("Total points  : %,d%n", config.totalPoints());
        System.out.printf("Threads       : %d%n", config.numThreads());
        System.out.printf("Repetitions   : %d%n%n", repetitions);
        System.out.printf("%-11s %14s %13s %12s%n", "", "average pi", "median error", "median ms");
        System.out.printf("%-11s %14.10f %13.2e %12.3f%n", "Sequential", average(seqPis), medianError(seqPis), median(seqTimes));
        System.out.printf("%-11s %14.10f %13.2e %12.3f%n%n", "Parallel", average(parPis), medianError(parPis), median(parTimes));
        System.out.printf("Expected error for this N : about %.2e (1.64 / sqrt(N))%n", expectedError(config.totalPoints()));
        System.out.printf("Speedup                   : %.2fx -> %s%n", speedup,
                speedup > 1 ? "parallel was faster" : "sequential was faster (too few points to pay for the threads)");
        System.out.printf("Efficiency                : %.2f (speedup / threads)%n", speedup / config.numThreads());
        System.out.println("Actual pi                 : " + Math.PI);
        System.out.println("======================================");
    }

    private static boolean askRunAgain(Scanner scanner) {
        while (true) {
            System.out.println("\nRun another experiment?");
            System.out.println("1. Yes");
            System.out.println("2. No");
            System.out.print("Choose: ");
            String choice = scanner.nextLine().trim();
            if (choice.equals("1")) {
                System.out.println();
                return true;
            }
            if (choice.equals("2")) {
                return false;
            }
            System.out.println("Invalid choice. Enter 1 or 2.");
        }
    }

    /** Accepts whole numbers like 10000000, 10,000,000 or 1e7. */
    private static long readPositiveLong(Scanner scanner, String message) {
        while (true) {
            System.out.print(message);
            String text = scanner.nextLine().trim().replace(",", "").replace("_", "");
            try {
                double value = Double.parseDouble(text);
                if (value >= 1 && value == Math.floor(value) && value <= 1e12) {
                    return (long) value;
                }
            } catch (NumberFormatException e) {
                // fall through to the error message
            }
            System.out.println("Invalid input. Enter a positive whole number.");
        }
    }

    // ------------------------------------------------------------------ warm-up

    private static final long WARM_UP_POINTS = 10_000_000;
    private static final int WARM_UP_ROUNDS = 5;

    /**
     * Runs both estimators a few times before anything is timed. Java starts by interpreting the
     * code and compiles the hot loop (and the thread-pool code) only after it has run for a while.
     * With a single warm-up run that compilation was still going on during trial 1, so the first
     * parallel time came out too high. Several rounds of 10 million points with the same thread
     * count finish it. The compiled code does not depend on N, so the size of the warm-up can be fixed.
     */
    static void warmUp(PiEstimator sequential, PiEstimator parallel, int threads) {
        SimulationConfig warmUpConfig = new SimulationConfig(WARM_UP_POINTS, threads);
        for (int i = 0; i < WARM_UP_ROUNDS; i++) {
            sequential.estimatePi(warmUpConfig);
            parallel.estimatePi(warmUpConfig);
        }
    }

    // ------------------------------------------------------------------ small math helpers

    /** Standard error of the estimate: 4 * sqrt(p(1-p)/N) with p = pi/4, about 1.64 / sqrt(N). */
    static double expectedError(long n) {
        double p = Math.PI / 4;
        return 4 * Math.sqrt(p * (1 - p) / n);
    }

    private static double average(double[] values) {
        return Arrays.stream(values).average().orElse(Double.NaN);
    }

    /** Median of |pi - estimate| over the trials. */
    private static double medianError(double[] pis) {
        return median(Arrays.stream(pis).map(pi -> Math.abs(pi - Math.PI)).toArray());
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int mid = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
    }
}
