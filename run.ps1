# Build and run the Monte Carlo pi project.
#   .\run.cmd       -> compile + terminal mode (asks for points, threads, repetitions)
#   .\run.cmd -Ui   -> compile + web UI in your browser (http://localhost:8080)
param([switch]$Ui)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (Test-Path out) { Remove-Item -Recurse -Force out }
$sources = (Get-ChildItem -Recurse src -Filter *.java).FullName
javac --release 17 -d out $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if ($Ui) {
    java -cp out pi.PiWebServer
} else {
    java -cp out pi.PiExperimentRunner
}
