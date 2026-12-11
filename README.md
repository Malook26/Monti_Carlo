# Monte Carlo π — Executors & Futures (Project 3)

Estimate π by throwing random points into a square, first with one thread, then with a fixed thread pool
(`ExecutorService`, `Callable`, `Future`), and compare the speed and accuracy.

Requires Java 17+.

## Run

```powershell
.\run.cmd       # terminal mode: asks for points, threads and repetitions
.\run.cmd -Ui   # web UI in your browser
```

**Terminal mode** asks for the number of points (`10000000` or `1e7`), threads and repetitions, shows each trial,
then a summary (median time and median error for each version, speedup, efficiency), then asks
`Run another experiment? 1. Yes 2. No` until you choose 2.

**Web UI** opens http://localhost:8080: enter points, threads and repetitions, press Run, and see the median time and
median error of each version, the speedup, the Monte Carlo graph, a bar chart per trial, and a table of all your runs.
Press Ctrl+C in the terminal to stop it.

Both modes first run a warm-up (5 rounds of both versions on 10 million points) so the JIT has finished compiling
the loops before anything is timed. Measure with the laptop plugged in: on battery, Windows slows the CPU.

## Files

| File | What it does |
|---|---|
| `src/pi/SimulationConfig.java` | Settings for one run: number of points and threads (rejects invalid values) |
| `src/pi/PiEstimator.java` | Interface shared by both estimators: count points inside, estimate π |
| `src/pi/SequentialPiEstimator.java` | One thread throws all the points |
| `src/pi/ParallelPiEstimator.java` | Fixed thread pool: one `Callable` per chunk, results summed from the `Future`s |
| `src/pi/PiExperimentRunner.java` | Terminal mode, warm-up, timing and the summary |
| `src/pi/PiWebServer.java` | Small web server (built into the JDK) behind the web UI |
| `web/index.html` | The web UI page |
| `results/` | Measured results used in the report (`results.csv`, plots, web UI screenshot) |

## Requirements checklist

| Requirement | Where |
|---|---|
| `SequentialPiEstimator` | `src/pi/SequentialPiEstimator.java` |
| `ParallelPiEstimator` with a fixed thread pool, `Callable` and `Future` | `src/pi/ParallelPiEstimator.java` |
| `SimulationConfig`, `PiEstimator` | `src/pi/` |
| `PiExperimentRunner`: points, threads and repetitions chosen by the user; runtime and error measured | `.\run.cmd` or `.\run.cmd -Ui` |
| Results for different N and thread counts | `results/results.csv`, `results/*.png`, the report |