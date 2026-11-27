﻿# 从库读取豆包密钥（不打印），直接探测 images/generations，只输出状态与错误码
$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$dbArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e ""SELECT api_key, base_url, model_id FROM llm_model WHERE id=16;"""
$row = (cmd /c "`"$mysql`" $dbArgs 2>nul" | Select-Object -First 1)
if (-not $row) { Write-Output 'MODEL-NOT-FOUND'; exit 1 }
$parts = $row -split "`t"
$key = $parts[0].Trim(); $baseUrl = $parts[1].Trim(); $modelId = $parts[2].Trim()
Write-Output ('BASE_URL=' + $baseUrl)
Write-Output ('MODEL=' + $modelId)
Write-Output ('KEY_MASKED=' + $key.Substring(0,6) + '****' + $key.Substring($key.Length-4))

$tmp = Join-Path $env:Temp 'kg_probe_body.json'
'{"model":"' + $modelId + '","prompt":"a simple red circle on white background","size":"1024x1024","response_format":"url","n":1}' | Out-File -FilePath $tmp -Encoding ascii
$outJson = Join-Path $env:Temp 'kg_probe_resp.json'
$code = curl.exe -s -o $outJson -w '%{http_code}' -X POST ($baseUrl + '/images/generations') -H ('Authorization: Bearer ' + $key) -H 'Content-Type: application/json' --data ('@' + $tmp) --max-time 60
Write-Output ('HTTP=' + $code)
$resp = Get-Content $outJson -Raw -Encoding UTF8
if ($resp.Length -gt 600) { $resp = $resp.Substring(0, 600) }
Write-Output ('RESP=' + $resp)
