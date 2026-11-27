@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo ============================================================
echo  Clear all three-end test data
echo  Keep : accounts / classes / knowledge / model config
echo  Keep : earliest 10 active non-variant parent questions
echo  Clear: assignments / answers / chat / microcourse / tasks
echo         security events / audit logs / uploaded files
echo  A full database backup is made before deleting anything
echo ============================================================
echo.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0_clean_all_test_data.ps1"
set EXIT_CODE=%ERRORLEVEL%
echo.
if not "%EXIT_CODE%"=="0" (
  echo [FAILED] exit code %EXIT_CODE%, see the log above
  echo If it is a DELETE privilege error on audit tables, run as a MySQL root account.
) else (
  echo [OK] cleanup finished
)
pause
