# Build, test and run the Monte Carlo pi project.
#   .\run.cmd            -> compile + tests + interactive mode (asks for points, threads, repetitions)
#   .\run.cmd -Ui        -> compile + tests + web UI in your browser (http://localhost:8080)
#   .\run.cmd -Full      -> compile + tests + full experiment (table + results/results.csv) + plots
#   .\run.cmd -TestsOnly -> compile + tests
param([switch]$Ui, [switch]$Full, [switch]$TestsOnly)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (Test-Path out) { Remove-Item -Recurse -Force out }
$sources = (Get-ChildItem -Recurse src, test -Filter *.java).FullName
javac --release 17 -d out $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

java -cp out pi.PiEstimatorTests
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
if ($TestsOnly) { exit 0 }

if ($Ui) {
    java -cp out pi.PiWebServer
} elseif ($Full) {
    java -cp out pi.PiExperimentRunner --full
    python scripts/plot_results.py
} else {
    java -cp out pi.PiExperimentRunner
}
