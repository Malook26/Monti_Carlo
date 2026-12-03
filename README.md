# Monte Carlo π — Executors & Futures (Project 3)

Requires Java 17+ (tested on OpenJDK 25). Plots also need Python 3 + matplotlib.

## Run

```powershell
.\run.cmd            # compile, run 12 tests, then interactive mode (asks for points, threads, repetitions)
.\run.cmd -Visual    # compile, tests, live visualizer window (points, pi vs N, error vs N)
.\run.cmd -Full      # compile, tests, full experiments (~1 min), plots
.\run.cmd -Quick     # compile, tests, small demo run (good for the presentation)
.\run.cmd -TestsOnly
```

`run.cmd` calls `run.ps1` with `-ExecutionPolicy Bypass`, so it works even where Windows blocks PowerShell scripts.
Run the full experiments with the laptop plugged in: on battery, Windows caps CPU power and timings become unreliable.

Manual commands:

```powershell
javac --release 17 -d out (Get-ChildItem -Recurse src,test -Filter *.java).FullName
java -cp out pi.PiEstimatorTests
java -cp out pi.PiExperimentRunner --points 1e6,1e7,1e8 --threads 1,2,4,8,16 --runs 7 --out results
python scripts/plot_results.py results
```

In interactive mode, press Enter to accept a default. After each experiment the program asks `Run another experiment? 1. Yes 2. No` and keeps going until you choose 2.
Running `java -cp out pi.PiExperimentRunner` with no options starts interactive mode; with options it runs the batch experiments.

The live visualizer plots the first 300,000 points as they land, then keeps adding larger and larger batches with `ParallelPiEstimator`, the thread pool, up to the target N. It shows the running estimate inside its 95% band and the error falling like 1/√N. Buttons: Start/Pause, Reset, threads, target N, and Save PNG, which saves to `results/visualizer.png`. You can also save a picture without opening the window: `java -cp out pi.PiVisualizer --seed 2026 --target 1e8 --snapshot results/visualizer.png`.

`java -cp out pi.PiExperimentRunner --help` lists all options (seed, warm-up, tasks per thread, ...).

## Layout

| Path | Contents |
|---|---|
| `src/pi/` | `SimulationConfig`, `PiEstimator`, `SequentialPiEstimator`, `ParallelPiEstimator`, `PiExperimentRunner`, `InteractiveSession`, `PiVisualizer`, plus `EstimationResult`, `MonteCarloKernel`, `EstimationException` |
| `test/pi/PiEstimatorTests.java` | 12 automated tests (accuracy, seq/par agreement, exact splitting, reproducibility, exception propagation) |
| `scripts/plot_results.py` | Turns the CSVs into figures |
| `results/` | CSVs (`scaling`, `granularity`, `convergence`, `trace`, `raw_runs`), PNG figures, experiment and test logs |
