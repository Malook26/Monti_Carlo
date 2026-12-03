# Build, test and run the Monte Carlo pi project.
#   .\run.ps1            -> compile + tests + interactive mode (asks for points, threads, repetitions)
#   .\run.ps1 -Visual    -> compile + tests + live visualizer window
#   .\run.ps1 -Full      -> compile + tests + full experiments + plots (results/)
#   .\run.ps1 -Quick     -> compile + tests + small demo run (~10 s)
#   .\run.ps1 -TestsOnly -> compile + tests
param([switch]$Visual, [switch]$Full, [switch]$Quick, [switch]$TestsOnly)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (Test-Path out) { Remove-Item -Recurse -Force out }
$sources = (Get-ChildItem -Recurse src, test -Filter *.java).FullName
javac --release 17 -d out $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

java -cp out pi.PiEstimatorTests
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
if ($TestsOnly) { exit 0 }

if ($Quick) {
    java -cp out pi.PiExperimentRunner --quick --out results-quick
    python scripts/plot_results.py results-quick
} elseif ($Visual) {
    java -cp out pi.PiExperimentRunner --visual
} elseif ($Full) {
    java -cp out pi.PiExperimentRunner --out results
    python scripts/plot_results.py results
} else {
    java -cp out pi.PiExperimentRunner
}
