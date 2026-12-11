@echo off
rem Runs run.ps1 without changing the system's PowerShell execution policy.
rem   run       -> terminal mode
rem   run -Ui   -> web UI
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0run.ps1" %*
