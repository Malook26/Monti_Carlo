"""Makes the plots from results/results.csv.  Usage: python scripts/plot_results.py"""
import csv
import os

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

folder = "results"
rows = list(csv.DictReader(open(os.path.join(folder, "results.csv"))))
for r in rows:
    r["points"] = int(r["points"])
    r["threads"] = int(r["threads"])
    for key in ("median_ms", "speedup", "mean_abs_error", "expected_error"):
        r[key] = float(r[key])
sizes = sorted({r["points"] for r in rows})
parallel = [r for r in rows if r["estimator"] == "parallel"]
sequential = [r for r in rows if r["estimator"] == "sequential"]

# 1. speedup vs threads, one line per N
plt.figure(figsize=(7, 4.5))
for n in sizes:
    pts = sorted((r["threads"], r["speedup"]) for r in parallel if r["points"] == n)
    plt.plot([p[0] for p in pts], [p[1] for p in pts], marker="o", label=f"N = {n:,}")
threads = sorted({r["threads"] for r in parallel})
plt.plot(threads, threads, "k--", alpha=0.4, label="ideal (speedup = threads)")
plt.xscale("log", base=2)
plt.xticks(threads, [str(t) for t in threads])
plt.xlabel("threads")
plt.ylabel("speedup (sequential time / parallel time)")
plt.title("Speedup vs number of threads")
plt.grid(alpha=0.3)
plt.legend(fontsize=8)
plt.tight_layout()
plt.savefig(os.path.join(folder, "speedup.png"), dpi=150)

# 2. runtime vs N
plt.figure(figsize=(7, 4.5))
plt.plot([r["points"] for r in sequential], [r["median_ms"] for r in sequential], "k-o", label="sequential")
for t in threads:
    pts = sorted((r["points"], r["median_ms"]) for r in parallel if r["threads"] == t)
    plt.plot([p[0] for p in pts], [p[1] for p in pts], marker=".", label=f"parallel, {t} threads")
plt.xscale("log")
plt.yscale("log")
plt.xlabel("N (points)")
plt.ylabel("median time (ms)")
plt.title("Runtime vs number of points")
plt.grid(alpha=0.3, which="both")
plt.legend(fontsize=8)
plt.tight_layout()
plt.savefig(os.path.join(folder, "runtime.png"), dpi=150)

# 3. error vs N with the expected 1.64/sqrt(N) line
plt.figure(figsize=(7, 4.5))
plt.plot(sizes, [next(r["expected_error"] for r in sequential if r["points"] == n) for n in sizes],
         "k--", label="expected error 1.64/sqrt(N)")
plt.plot([r["points"] for r in sequential], [r["mean_abs_error"] for r in sequential], "o-", label="sequential")
big = max(threads)
pts = sorted((r["points"], r["mean_abs_error"]) for r in parallel if r["threads"] == big)
plt.plot([p[0] for p in pts], [p[1] for p in pts], "s-", label=f"parallel, {big} threads")
plt.xscale("log")
plt.yscale("log")
plt.xlabel("N (points)")
plt.ylabel("mean |estimate - pi|")
plt.title("Error shrinks like 1/sqrt(N)")
plt.grid(alpha=0.3, which="both")
plt.legend(fontsize=8)
plt.tight_layout()
plt.savefig(os.path.join(folder, "error.png"), dpi=150)

print("Saved speedup.png, runtime.png and error.png in", folder)
