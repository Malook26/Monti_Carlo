package pi;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Interactive console mode: asks for N, threads, repetitions and seed, runs the sequential and
 * parallel estimators, prints every trial and a summary, then asks whether to run another
 * experiment. Uses the same estimators as the batch experiments; it only adds the menu.
 */
public final class InteractiveSession {

    private static final int YES = 1;
    private static final int NO = 2;

    private final BufferedReader in;
    private final PrintStream out;

    public InteractiveSession(BufferedReader in, PrintStream out) {
        this.in = in;
        this.out = out;
    }

    public static void main(String[] args) {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        new InteractiveSession(in, System.out).run();
    }

    public void run() {
        out.println("======================================");
        out.println("       MONTE CARLO PI ESTIMATOR");
        out.println("======================================");
        out.println("Press Enter to accept the [default] value.");

        int cores = Runtime.getRuntime().availableProcessors();
        try (SequentialPiEstimator sequential = new SequentialPiEstimator();
             ParallelPiEstimator parallel = new ParallelPiEstimator()) {
            do {
                long points = readPositiveLong("Enter number of points (e.g. 10000000 or 1e7)", 10_000_000L);
                int threads = (int) readPositiveLong("Enter number of threads", cores);
                int repetitions = (int) readPositiveLong("Enter number of repetitions", 5);
                Long seed = readOptionalSeed();

                runExperiment(sequential, parallel, points, threads, repetitions, seed);
            } while (askRunAgain());
        } catch (EndOfInputException e) {
            out.println();
            out.println("No more input.");
        }
        out.println("Goodbye.");
    }

    // ------------------------------------------------------------------ one experiment

    private void runExperiment(PiEstimator sequential, PiEstimator parallel,
                               long points, int threads, int repetitions, Long seed) {
        SimulationConfig base = new SimulationConfig(points, threads, 1, null);

        out.println();
        out.println("Performing warm-up...");
        for (int i = 0; i < 3; i++) {
            sequential.estimate(base);
            parallel.estimate(base);
        }
        out.println("Warm-up completed.");
        out.println();
        out.println("Running experiments...");
        out.println();

        double[] seqTimes = new double[repetitions];
        double[] parTimes = new double[repetitions];
        double[] seqPis = new double[repetitions];
        double[] parPis = new double[repetitions];

        for (int r = 0; r < repetitions; r++) {
            SimulationConfig cfg = (seed == null) ? base : base.withSeed(seed + r);
            EstimationResult s = sequential.estimate(cfg);
            EstimationResult p = parallel.estimate(cfg);
            seqTimes[r] = s.elapsedMillis();
            parTimes[r] = p.elapsedMillis();
            seqPis[r] = s.pi();
            parPis[r] = p.pi();

            out.printf("Trial %d/%d%n", r + 1, repetitions);
            out.printf("Sequential | Pi: %.10f | Error: %.3e | Time: %10.3f ms%n", s.pi(), s.absoluteError(), s.elapsedMillis());
            out.printf("Parallel   | Pi: %.10f | Error: %.3e | Time: %10.3f ms%n", p.pi(), p.absoluteError(), p.elapsedMillis());
            out.println("--------------------------------------");
        }

        printSummary(points, threads, repetitions, seed, seqTimes, parTimes, seqPis, parPis);
    }

    private void printSummary(long points, int threads, int repetitions, Long seed,
                              double[] seqTimes, double[] parTimes, double[] seqPis, double[] parPis) {
        double seqMedian = median(seqTimes);
        double parMedian = median(parTimes);
        double speedup = seqMedian / parMedian;
        double seqMeanPi = mean(seqPis);
        double parMeanPi = mean(parPis);
        double se = EstimationResult.theoreticalStandardError(points);
        // difference of two run-means: SE = se/sqrt(reps) * sqrt(2)
        double z = Math.abs(seqMeanPi - parMeanPi) / (se / Math.sqrt(repetitions) * Math.sqrt(2));

        out.println();
        out.println("======================================");
        out.println("             FINAL RESULTS");
        out.println("======================================");
        out.printf("Total points      : %,d%n", points);
        out.printf("Threads           : %d (CPU has %d)%n", threads, Runtime.getRuntime().availableProcessors());
        out.printf("Repetitions       : %d%n", repetitions);
        out.printf("Seed              : %s%n", seed == null ? "random" : seed + " (repeatable)");
        out.println();
        out.printf("%-12s %14s %14s %12s %12s%n", "", "mean pi", "mean |error|", "median ms", "stdev ms");
        out.printf("%-12s %14.10f %14.3e %12.3f %12.3f%n", "Sequential", seqMeanPi,
                meanAbsError(seqPis), seqMedian, stdev(seqTimes));
        out.printf("%-12s %14.10f %14.3e %12.3f %12.3f%n", "Parallel", parMeanPi,
                meanAbsError(parPis), parMedian, stdev(parTimes));
        out.println();
        out.printf("Expected error (1 SE) for this N : %.3e%n", se);
        out.printf("Seq vs parallel difference       : z = %.2f -> %s%n", z,
                z < 3 ? "agree within statistical error" : "DIFFER more than expected");
        out.printf("Speedup (median times)           : %.2fx -> %s%n", speedup,
                speedup > 1.05 ? "parallel was faster"
                        : speedup < 0.95 ? "sequential was faster (N too small to pay for task overhead)"
                        : "about the same");
        out.printf("Efficiency (speedup / threads)   : %.2f%n", speedup / threads);
        out.println("Actual pi                        : " + Math.PI);
        out.println("======================================");
    }

    // ------------------------------------------------------------------ input

    private boolean askRunAgain() {
        while (true) {
            out.println();
            out.println("Run another experiment?");
            out.println("  1. Yes");
            out.println("  2. No");
            out.print("Choose 1 or 2: ");
            String line = readLine().trim();
            if (line.equals(String.valueOf(YES))) {
                out.println();
                return true;
            }
            if (line.equals(String.valueOf(NO))) {
                return false;
            }
            out.println("Invalid choice. Enter 1 for Yes or 2 for No.");
        }
    }

    private long readPositiveLong(String prompt, long defaultValue) {
        while (true) {
            out.printf("%s [%,d]: ", prompt, defaultValue);
            String line = readLine().trim();
            if (line.isEmpty()) {
                return defaultValue;
            }
            Long value = parseCount(line);
            if (value != null && value > 0 && value <= Integer.MAX_VALUE * 100L) {
                return value;
            }
            out.println("Invalid input. Enter a positive whole number.");
        }
    }

    private Long readOptionalSeed() {
        while (true) {
            out.print("Enter seed for repeatable results [blank = random]: ");
            String line = readLine().trim();
            if (line.isEmpty()) {
                return null;
            }
            try {
                return Long.parseLong(line);
            } catch (NumberFormatException e) {
                out.println("Invalid input. Enter a whole number, or leave blank.");
            }
        }
    }

    /** Accepts 10000000, 10,000,000, 10_000_000 and 1e7. Returns null if not a whole number. */
    static Long parseCount(String text) {
        String s = text.replace(",", "").replace("_", "");
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            // try scientific notation below
        }
        try {
            double d = Double.parseDouble(s);
            if (d == Math.rint(d) && d >= 1 && d < 9.0e18) {
                return (long) d;
            }
        } catch (NumberFormatException ignored) {
            // not a number
        }
        return null;
    }

    private String readLine() {
        try {
            String line = in.readLine();
            if (line == null) {
                throw new EndOfInputException();
            }
            return line;
        } catch (IOException e) {
            throw new EndOfInputException();
        }
    }

    /** Input stream closed (e.g. Ctrl+Z / piped input ran out): end the session cleanly. */
    private static final class EndOfInputException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    // ------------------------------------------------------------------ stats

    private static double mean(double[] v) {
        return Arrays.stream(v).average().orElse(Double.NaN);
    }

    private static double meanAbsError(double[] pis) {
        return Arrays.stream(pis).map(p -> Math.abs(p - Math.PI)).average().orElse(Double.NaN);
    }

    private static double median(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        int m = s.length / 2;
        return (s.length % 2 == 1) ? s[m] : (s[m - 1] + s[m]) / 2.0;
    }

    private static double stdev(double[] v) {
        if (v.length < 2) {
            return 0;
        }
        double m = mean(v);
        double ss = 0;
        for (double x : v) {
            ss += (x - m) * (x - m);
        }
        return Math.sqrt(ss / (v.length - 1));
    }
}
