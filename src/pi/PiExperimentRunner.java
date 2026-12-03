package pi;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Scanner;

/**
 * Runs the experiments.
 *
 *   java -cp out pi.PiExperimentRunner          asks for points, threads and repetitions, repeats until "2. No"
 *   java -cp out pi.PiExperimentRunner --full   tries every N and thread count, prints a table, saves results/results.csv
 *
 * Timing: a warm-up run first (so the JIT compiles the loop), then several timed runs.
 * We report the median time because it ignores one-off slow runs.
 */
public class PiExperimentRunner {

    private static final long[] FULL_POINTS = {10_000, 100_000, 1_000_000, 10_000_000, 100_000_000};
    private static final int[] FULL_THREADS = {1, 2, 4, 8, 16};
    private static final int FULL_REPETITIONS = 5;

    private final PiEstimator sequential = new SequentialPiEstimator();
    private final PiEstimator parallel = new ParallelPiEstimator();

    public static void main(String[] args) throws IOException {
        Locale.setDefault(Locale.ROOT);
        PiExperimentRunner runner = new PiExperimentRunner();
        if (args.length > 0 && args[0].equals("--full")) {
            runner.runFullExperiment();
        } else {
            runner.runInteractive();
        }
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
        sequential.estimatePi(config);
        parallel.estimatePi(config);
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
        System.out.printf("%-11s %14s %12s %12s%n", "", "average pi", "avg error", "median ms");
        System.out.printf("%-11s %14.10f %12.2e %12.3f%n", "Sequential", average(seqPis), averageError(seqPis), median(seqTimes));
        System.out.printf("%-11s %14.10f %12.2e %12.3f%n%n", "Parallel", average(parPis), averageError(parPis), median(parTimes));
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

    // ------------------------------------------------------------------ full experiment

    private void runFullExperiment() throws IOException {
        int cores = Runtime.getRuntime().availableProcessors();
        System.out.printf("Full experiment: N = 1e4..1e8, threads = %s, %d timed runs each (median). CPU threads: %d%n%n",
                Arrays.toString(FULL_THREADS), FULL_REPETITIONS, cores);

        // warm-up so the JIT compiles both loops before anything is timed
        SimulationConfig warmUp = new SimulationConfig(10_000_000, cores);
        for (int i = 0; i < 3; i++) {
            sequential.estimatePi(warmUp);
            parallel.estimatePi(warmUp);
        }

        Path out = Path.of("results", "results.csv");
        Files.createDirectories(out.getParent());
        try (PrintWriter csv = new PrintWriter(Files.newBufferedWriter(out))) {
            csv.println("points,estimator,threads,median_ms,speedup,efficiency,mean_pi,mean_abs_error,expected_error");
            System.out.printf("%12s %-10s %7s %12s %8s %10s %14s %12s%n",
                    "points", "estimator", "threads", "median ms", "speedup", "efficiency", "mean pi", "mean error");

            for (long n : FULL_POINTS) {
                Measurement seq = measure(sequential, new SimulationConfig(n, 1));
                print(csv, n, "sequential", 1, seq, seq.medianMs);
                for (int threads : FULL_THREADS) {
                    Measurement par = measure(parallel, new SimulationConfig(n, threads));
                    print(csv, n, "parallel", threads, par, seq.medianMs);
                }
                System.out.println();
            }
        }
        System.out.println("Saved " + out.toAbsolutePath());
    }

    /** Result of several timed runs of one configuration. */
    private record Measurement(double medianMs, double meanPi, double meanError) { }

    private static Measurement measure(PiEstimator estimator, SimulationConfig config) {
        estimator.estimatePi(config); // warm-up for this size
        double[] times = new double[FULL_REPETITIONS];
        double[] pis = new double[FULL_REPETITIONS];
        for (int i = 0; i < FULL_REPETITIONS; i++) {
            long start = System.nanoTime();
            pis[i] = estimator.estimatePi(config);
            times[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        return new Measurement(median(times), average(pis), averageError(pis));
    }

    private static void print(PrintWriter csv, long n, String name, int threads, Measurement m, double seqMs) {
        double speedup = seqMs / m.medianMs;
        double efficiency = speedup / threads;
        System.out.printf("%,12d %-10s %7d %12.3f %8.2f %10.2f %14.8f %12.2e%n",
                n, name, threads, m.medianMs, speedup, efficiency, m.meanPi, m.meanError);
        csv.printf("%d,%s,%d,%.4f,%.4f,%.4f,%.10f,%.6e,%.6e%n",
                n, name, threads, m.medianMs, speedup, efficiency, m.meanPi, m.meanError, expectedError(n));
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

    private static double averageError(double[] pis) {
        return Arrays.stream(pis).map(pi -> Math.abs(pi - Math.PI)).average().orElse(Double.NaN);
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int mid = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
    }
}
