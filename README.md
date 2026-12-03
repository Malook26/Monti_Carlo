# Monte Carlo π — Executors & Futures (Project 3)

Estimate π by throwing random points into a square, first with one thread, then with a fixed thread pool
(`ExecutorService`, `Callable`, `Future`), and compare the speed and accuracy.

Requires Java 17+. The plots also need Python 3 with matplotlib.

## Run

```powershell
.\run.cmd              # compile, run the tests, then ask for points, threads and repetitions
.\run.cmd -Ui          # compile, tests, open the web UI in your browser
.\run.cmd -Full        # compile, tests, try every N and thread count, save results/ + plots
.\run.cmd -TestsOnly   # compile and run the tests
```

In the normal mode the program asks for the number of points (`10000000` or `1e7`), threads and repetitions,
shows each trial and a summary, then asks `Run another experiment? 1. Yes 2. No` until you choose 2.

The web UI (`.\run.cmd -Ui`) opens http://localhost:8080: enter points, threads and repetitions, press Run, and see the timings, speedup, a bar chart per trial, a picture of the random points, and a table of all your runs. Press Ctrl+C in the terminal to stop it.

Run the full experiment with the laptop plugged in: on battery, Windows slows the CPU and the timings are unreliable.

## Files

| File | What it does |
|---|---|
| `src/pi/SimulationConfig.java` | Settings for one run: number of points and threads (rejects invalid values) |
| `src/pi/PiEstimator.java` | Interface shared by both estimators: count points inside, estimate π |
| `src/pi/SequentialPiEstimator.java` | One thread throws all the points |
| `src/pi/ParallelPiEstimator.java` | Fixed thread pool: one `Callable` per chunk, results summed from the `Future`s |
| `src/pi/PiExperimentRunner.java` | Interactive menu, and the full experiment (`--full`) that writes the table |
| `src/pi/PiWebServer.java` | Small web server (built into the JDK) behind the web UI |
| `web/index.html` | The web UI page |
| `test/pi/PiEstimatorTests.java` | 6 automated tests |
| `scripts/plot_results.py` | Turns `results/results.csv` into `speedup.png`, `runtime.png`, `error.png` |
| `results/` | `results.csv`, the plots, and the logs of the measured run |

## Requirements checklist

| Requirement | Where |
|---|---|
| `SequentialPiEstimator` | `src/pi/SequentialPiEstimator.java` |
| `ParallelPiEstimator` with a fixed thread pool, `Callable` and `Future` | `src/pi/ParallelPiEstimator.java` |
| `SimulationConfig`, `PiEstimator` | `src/pi/` |
| `PiExperimentRunner` varying points and threads, measuring runtime and error | `.\run.cmd -Full` |
| Tables and plots | `results/results.csv`, `results/*.png` |
| Repeatable evidence: tests and measured runs | `.\run.cmd -TestsOnly`, `results/test_log.txt`, `results/experiment_log.txt` |
