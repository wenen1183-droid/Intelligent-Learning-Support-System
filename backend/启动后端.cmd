@echo off
cd /d "%~dp0"
echo Starting SmartStudy backend...
echo Log file: %~dp0backend-run.log
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0_run.ps1" > "%~dp0backend-run.log" 2>&1
set EXIT_CODE=%ERRORLEVEL%
echo.
if not "%EXIT_CODE%"=="0" (
  echo Backend exited with code %EXIT_CODE%. Last log lines:
  echo ------------------------------------------------------------
  powershell -NoProfile -Command "Get-Content '%~dp0backend-run.log' -Tail 60"
  echo ------------------------------------------------------------
)
echo Backend process ended. Full log: %~dp0backend-run.log
pause
