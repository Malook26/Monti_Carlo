package pi;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.function.Supplier;

/**
 * Runs the experiments for the report and exports CSV files.
 *
 * <ol>
 *   <li><b>Scaling</b>: every N x thread count; warm-up runs, then repeated timed runs; median time,
 *       speedup = T_seq / T_par, efficiency = speedup / threads, and a z-score checking that the
 *       sequential and parallel means agree statistically.</li>
 *   <li><b>Granularity</b>: fixed N and threads, varying tasks-per-thread.</li>
 *   <li><b>Convergence</b>: N = 10^2..10^k, many independent repeats each; empirical spread of the
 *       estimates vs the theoretical 1.642/sqrt(N).</li>
 *   <li><b>Trace</b>: one long run, estimate recorded at log-spaced checkpoints (pi vs N curve).</li>
 * </ol>
 *
 * Usage: java -cp out pi.PiExperimentRunner [options]   (run with --help for the list)
 */
public final class PiExperimentRunner {

    private final Options opt;
    private final List<String[]> rawRows = new ArrayList<>();

    private PiExperimentRunner(Options opt) {
        this.opt = opt;
    }

    public static void main(String[] args) throws IOException {
        Locale.setDefault(Locale.ROOT);
        if (args.length == 0) {
            // no options: ask the user for N, threads and repetitions (menu loops until "2. No")
            InteractiveSession.main(args);
            return;
        }
        if (args[0].equals("--visual")) {
            // live Swing visualizer; remaining args: --threads --target --seed --snapshot
            PiVisualizer.main(Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        Options opt = Options.parse(args);
        new PiExperimentRunner(opt).runAll();
    }

    private void runAll() throws IOException {
        Files.createDirectories(opt.outDir);
        printEnvironment();

        try (SequentialPiEstimator seq = new SequentialPiEstimator();
             ParallelPiEstimator par = new ParallelPiEstimator()) {

            globalWarmUp(seq, par);
            if (opt.scaling) {
                scalingExperiment(seq, par);
                granularityExperiment(par);
            }
            if (opt.convergence) {
                convergenceExperiment(par);
                traceExperiment();
            }
        }
        writeCsv("raw_runs.csv",
                "experiment,estimator,points,threads,tasks,run,seed,pi,abs_error,std_error,time_ms", rawRows);
        System.out.println("\nCSV files written to " + opt.outDir.toAbsolutePath());
    }

    // ------------------------------------------------------------------ experiments

    /** Lets the JIT compile the hot loop before anything is measured. */
    private void globalWarmUp(PiEstimator seq, PiEstimator par) {
        System.out.println("Global JIT warm-up...");
        SimulationConfig cfg = SimulationConfig.of(5_000_000, maxThreads()).withSeed(opt.seed);
        for (int i = 0; i < 5; i++) {
            seq.estimate(cfg);
            par.estimate(cfg);
        }
    }

    private void scalingExperiment(PiEstimator seq, PiEstimator par) throws IOException {
        header("1. Scaling: runtime, speedup and accuracy (" + opt.runs + " timed runs, "
                + opt.warmup + " warm-up, median reported)");
        System.out.printf("%-12s %-11s %7s %11s %11s %9s %8s %7s %13s %11s %6s%n",
                "N", "estimator", "threads", "median ms", "stdev ms", "speedup", "effic.", "tasks",
                "mean pi", "mean |err|", "z");

        List<String[]> rows = new ArrayList<>();
        for (long n : opt.points) {
            SimulationConfig base = new SimulationConfig(n, 1, opt.tasksPerThread, opt.seed);
            Summary s = measure("scaling", seq, base);
            printScalingRow(s, s, rows);
            for (int t : opt.threads) {
                Summary p = measure("scaling", par, base.withThreads(t));
                printScalingRow(p, s, rows);
            }
            System.out.println();
        }
        writeCsv("scaling.csv", "points,estimator,threads,tasks,median_ms,mean_ms,stdev_ms,min_ms,"
                + "speedup,efficiency,mean_pi,mean_abs_error,theoretical_se,z_vs_sequential", rows);
    }

    private void printScalingRow(Summary r, Summary seq, List<String[]> rows) {
        double speedup = seq.medianMs / r.medianMs;
        double efficiency = speedup / r.threads;
        // z-score of the difference between the two run-means (each mean has SE = sigma/sqrt(runs))
        double seMean = EstimationResult.theoreticalStandardError(r.points) / Math.sqrt(r.runs);
        double z = (r == seq) ? 0.0 : Math.abs(r.meanPi - seq.meanPi) / (seMean * Math.sqrt(2));
        System.out.printf("%-12s %-11s %7d %11.3f %11.3f %9.2f %8.2f %7d %13.8f %11.2e %6.2f%n",
                fmtN(r.points), r.estimator, r.threads, r.medianMs, r.stdevMs, speedup, efficiency,
                r.tasks, r.meanPi, r.meanAbsError, z);
        rows.add(new String[]{str(r.points), r.estimator, str(r.threads), str(r.tasks), str(r.medianMs),
                str(r.meanMs), str(r.stdevMs), str(r.minMs), str(speedup), str(efficiency), str(r.meanPi),
                str(r.meanAbsError), str(EstimationResult.theoreticalStandardError(r.points)), str(z)});
    }

    private void granularityExperiment(PiEstimator par) throws IOException {
        long n = opt.points[opt.points.length - 1];
        int t = maxThreads();
        header("2. Granularity: N=" + fmtN(n) + ", threads=" + t + ", varying tasks per thread");
        System.out.printf("%-15s %7s %11s %11s%n", "tasks/thread", "tasks", "median ms", "stdev ms");
        List<String[]> rows = new ArrayList<>();
        for (int tpt : new int[]{1, 2, 4, 16, 64, 256}) {
            Summary s = measure("granularity", par, new SimulationConfig(n, t, tpt, opt.seed));
            System.out.printf("%-15d %7d %11.3f %11.3f%n", tpt, s.tasks, s.medianMs, s.stdevMs);
            rows.add(new String[]{str(n), str(t), str(tpt), str(s.tasks), str(s.medianMs), str(s.stdevMs)});
        }
        writeCsv("granularity.csv", "points,threads,tasks_per_thread,tasks,median_ms,stdev_ms", rows);
    }

    private void convergenceExperiment(PiEstimator par) throws IOException {
        header("3. Convergence: " + opt.convergenceRepeats + " independent runs per N (parallel, "
                + maxThreads() + " threads)");
        System.out.printf("%-14s %14s %13s %13s %13s %13s%n",
                "N", "mean pi", "empirical SD", "theory SE", "mean |err|", "RMSE");
        List<String[]> rows = new ArrayList<>();
        for (long n = 100; n <= opt.convergenceMaxPoints; n *= 10) {
            double[] est = new double[opt.convergenceRepeats];
            for (int r = 0; r < est.length; r++) {
                long seed = opt.seed + 1_000_003L * r + n;
                EstimationResult res = par.estimate(SimulationConfig.of(n, maxThreads()).withSeed(seed));
                est[r] = res.pi();
                record("convergence", res, r, seed);
            }
            double mean = mean(est);
            double sd = stdev(est, mean);
            double theory = EstimationResult.theoreticalStandardError(n);
            double meanAbs = Arrays.stream(est).map(v -> Math.abs(v - Math.PI)).average().orElse(0);
            double rmse = Math.sqrt(Arrays.stream(est).map(v -> (v - Math.PI) * (v - Math.PI)).average().orElse(0));
            System.out.printf("%-14s %14.8f %13.3e %13.3e %13.3e %13.3e%n", fmtN(n), mean, sd, theory, meanAbs, rmse);
            rows.add(new String[]{str(n), str(opt.convergenceRepeats), str(mean), str(sd), str(theory),
                    str(meanAbs), str(rmse)});
        }
        writeCsv("convergence.csv", "points,repeats,mean_pi,empirical_sd,theoretical_se,mean_abs_error,rmse", rows);
    }

    /** One long sequential stream; running estimate recorded at ~10 checkpoints per decade. */
    private void traceExperiment() throws IOException {
        header("4. Convergence trace (single run, pi vs N)");
        SplittableRandom rng = new SplittableRandom(opt.seed);
        List<String[]> rows = new ArrayList<>();
        long done = 0, inside = 0;
        double exp = 1.0;
        while (true) {
            long target = Math.round(Math.pow(10, exp));
            if (target > opt.convergenceMaxPoints) {
                break;
            }
            inside += MonteCarloKernel.countInside(target - done, rng);
            done = target;
            double pi = 4.0 * inside / done;
            rows.add(new String[]{str(done), str(pi), str(Math.abs(pi - Math.PI)),
                    str(EstimationResult.theoreticalStandardError(done))});
            exp += 0.1;
        }
        String[] last = rows.get(rows.size() - 1);
        System.out.println("checkpoints: " + rows.size() + ", final N=" + last[0] + " pi=" + last[1]);
        writeCsv("trace.csv", "points,pi_estimate,abs_error,theoretical_se", rows);
    }

    // ------------------------------------------------------------------ measurement

    /** Warm-up runs (discarded), then opt.runs timed runs, each with a different but fixed seed. */
    private Summary measure(String experiment, PiEstimator est, SimulationConfig cfg) {
        for (int i = 0; i < opt.warmup; i++) {
            est.estimate(cfg.withSeed(opt.seed - 1 - i));
        }
        double[] times = new double[opt.runs];
        double[] pis = new double[opt.runs];
        EstimationResult last = null;
        for (int r = 0; r < opt.runs; r++) {
            long seed = opt.seed + r;
            last = est.estimate(cfg.withSeed(seed));
            times[r] = last.elapsedMillis();
            pis[r] = last.pi();
            record(experiment, last, r, seed);
        }
        return new Summary(est.name(), cfg.totalPoints(), last.threads(), last.tasks(), opt.runs,
                median(times), mean(times), stdev(times, mean(times)), Arrays.stream(times).min().orElse(0),
                mean(pis), Arrays.stream(pis).map(v -> Math.abs(v - Math.PI)).average().orElse(0));
    }

    private record Summary(String estimator, long points, int threads, int tasks, int runs,
                           double medianMs, double meanMs, double stdevMs, double minMs,
                           double meanPi, double meanAbsError) {
    }

    private void record(String experiment, EstimationResult r, int run, long seed) {
        rawRows.add(new String[]{experiment, r.estimator(), str(r.totalPoints()), str(r.threads()), str(r.tasks()),
                str(run), str(seed), str(r.pi()), str(r.absoluteError()), str(r.standardError()),
                str(r.elapsedMillis())});
    }

    // ------------------------------------------------------------------ helpers

    private int maxThreads() {
        // largest requested thread count, but never more than the number of cores
        return Math.min(Arrays.stream(opt.threads).max().orElse(1), Runtime.getRuntime().availableProcessors());
    }

    private void printEnvironment() {
        System.out.println("Monte Carlo pi experiments");
        System.out.println("  Java     : " + System.getProperty("java.version") + " (" + System.getProperty("java.vm.name") + ")");
        System.out.println("  OS       : " + System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        System.out.println("  CPUs     : " + Runtime.getRuntime().availableProcessors() + " logical processors");
        System.out.println("  Points   : " + Arrays.toString(opt.points));
        System.out.println("  Threads  : " + Arrays.toString(opt.threads));
        System.out.println("  Runs     : " + opt.runs + " timed + " + opt.warmup + " warm-up, base seed " + opt.seed);
    }

    private void writeCsv(String file, String header, List<String[]> rows) throws IOException {
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(opt.outDir.resolve(file), StandardCharsets.UTF_8))) {
            w.println(header);
            for (String[] row : rows) {
                w.println(String.join(",", row));
            }
        }
    }

    private static void header(String title) {
        System.out.println("\n=== " + title + " ===");
    }

    private static String fmtN(long n) {
        return String.format("%,d", n);
    }

    private static String str(Object o) {
        return (o instanceof Double d) ? String.format(Locale.ROOT, "%.10g", d) : String.valueOf(o);
    }

    private static double mean(double[] v) {
        return Arrays.stream(v).average().orElse(Double.NaN);
    }

    private static double stdev(double[] v, double mean) {
        if (v.length < 2) {
            return 0;
        }
        double ss = 0;
        for (double x : v) {
            ss += (x - mean) * (x - mean);
        }
        return Math.sqrt(ss / (v.length - 1));
    }

    private static double median(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        int m = s.length / 2;
        return (s.length % 2 == 1) ? s[m] : (s[m - 1] + s[m]) / 2.0;
    }

    // ------------------------------------------------------------------ command-line options

    private static final class Options {
        long[] points = {10_000, 100_000, 1_000_000, 10_000_000, 100_000_000};
        int[] threads = defaultThreads();
        int runs = 7;
        int warmup = 3;
        long seed = 2026;
        int tasksPerThread = 1;
        int convergenceRepeats = 30;
        long convergenceMaxPoints = 100_000_000;
        boolean scaling = true;
        boolean convergence = true;
        Path outDir = Path.of("results");

        static int[] defaultThreads() {
            int cores = Runtime.getRuntime().availableProcessors();
            List<Integer> list = new ArrayList<>();
            for (int t = 1; t <= cores; t *= 2) {
                list.add(t);
            }
            if (list.get(list.size() - 1) != cores) {
                list.add(cores);
            }
            list.add(cores * 2);   // oversubscription, to show it does not help a CPU-bound task
            return list.stream().mapToInt(Integer::intValue).toArray();
        }

        static Options parse(String[] args) {
            Options o = new Options();
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                Supplier<String> next = nextValue(args, i, a);
                switch (a) {
                    case "--points" -> { o.points = parseLongs(next.get()); i++; }
                    case "--threads" -> { o.threads = Arrays.stream(parseLongs(next.get())).mapToInt(Math::toIntExact).toArray(); i++; }
                    case "--runs" -> { o.runs = Integer.parseInt(next.get()); i++; }
                    case "--warmup" -> { o.warmup = Integer.parseInt(next.get()); i++; }
                    case "--seed" -> { o.seed = Long.parseLong(next.get()); i++; }
                    case "--tasks-per-thread" -> { o.tasksPerThread = Integer.parseInt(next.get()); i++; }
                    case "--conv-repeats" -> { o.convergenceRepeats = Integer.parseInt(next.get()); i++; }
                    case "--conv-max" -> { o.convergenceMaxPoints = (long) Double.parseDouble(next.get()); i++; }
                    case "--out" -> { o.outDir = Path.of(next.get()); i++; }
                    case "--only-scaling" -> o.convergence = false;
                    case "--only-convergence" -> o.scaling = false;
                    case "--quick" -> {
                        o.points = new long[]{100_000, 1_000_000, 10_000_000};
                        o.runs = 3;
                        o.warmup = 1;
                        o.convergenceRepeats = 10;
                        o.convergenceMaxPoints = 10_000_000;
                    }
                    case "--help", "-h" -> { printHelp(); System.exit(0); }
                    default -> throw new IllegalArgumentException("unknown option " + a + " (try --help)");
                }
            }
            if (o.runs < 1 || o.warmup < 0 || o.convergenceRepeats < 2) {
                throw new IllegalArgumentException("need runs >= 1, warmup >= 0, conv-repeats >= 2");
            }
            return o;
        }

        private static Supplier<String> nextValue(String[] args, int i, String name) {
            return () -> {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException(name + " needs a value");
                }
                return args[i + 1];
            };
        }

        /** Accepts "1e6,1e7" or "1000000,10000000". */
        private static long[] parseLongs(String csv) {
            return Arrays.stream(csv.split(",")).map(String::trim).mapToLong(s -> (long) Double.parseDouble(s)).toArray();
        }

        private static void printHelp() {
            System.out.println("""
                    Options:
                      --points 1e5,1e6,1e7   sample sizes N for the scaling experiment
                      --threads 1,2,4,8      thread counts for the parallel estimator
                      --runs 7               timed runs per configuration (median reported)
                      --warmup 3             untimed warm-up runs per configuration
                      --seed 2026            base seed (runs are reproducible)
                      --tasks-per-thread 1   Callable tasks per thread in the scaling experiment
                      --conv-repeats 30      independent runs per N in the convergence experiment
                      --conv-max 1e8         largest N in the convergence experiment and trace
                      --out results          output folder for CSV files
                      --quick                small, fast configuration for a demo
                      --only-scaling | --only-convergence
                    """);
        }
    }
}
