$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$dbArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e ""SELECT call_type, status, COUNT(*) FROM ai_audit_log WHERE call_type IN ('LLM_KG_PLAN','IMAGE_GENERATE') GROUP BY call_type, status;"""
$out = (cmd /c "`"$mysql`" $dbArgs 2>nul" | Where-Object { $_ -ne $null -and $_ -ne '' })
Write-Output '===== ai_audit_log (M5) ====='
foreach ($line in $out) { Write-Output $line }
