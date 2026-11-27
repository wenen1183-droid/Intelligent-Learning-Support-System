﻿# =====================================================================
# _m5s2_plan_probe.ps1 —— 火山方舟 Agent Plan 专属密钥探测（密钥从库读，不打印）
# plan 网关无 /models 列表端点，直接对候选 seedream 模型逐一做最小图像生成验证
# =====================================================================
$ErrorActionPreference = 'Continue'
$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$dbArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e ""SELECT api_key FROM llm_model WHERE id=16;"""
$row = (cmd /c "`"$mysql`" $dbArgs 2>nul" | Select-Object -First 1)
if (-not $row) { Write-Output 'MODEL-NOT-FOUND'; exit 1 }
$key = $row.Trim()
Write-Output ('KEY_MASKED=' + $key.Substring(0,4) + '****' + $key.Substring($key.Length-4))

$planBase = 'https://ark.cn-beijing.volces.com/api/plan/v3'
$candidates = @(
    'doubao-seedream-5-0-pro-260628',
    'doubao-seedream-5-0-flash-260628',
    'doubao-seedream-4-0-250828',
    'doubao-seedream-4-0',
    'doubao-seedream-5-0'
)
foreach ($model in $candidates) {
    $body = Join-Path $env:Temp 'kg_plan_gen_body.json'
    '{"model":"' + $model + '","prompt":"a simple red circle on white background","size":"1024x1024","response_format":"url","n":1}' | Out-File -FilePath $body -Encoding ascii
    $out = Join-Path $env:Temp 'kg_plan_gen_resp.json'
    $code = curl.exe -s -o $out -w '%{http_code}' -X POST ($planBase + '/images/generations') `
        -H ('Authorization: Bearer ' + $key) -H 'Content-Type: application/json' --data ('@' + $body) --max-time 120
    $resp = ''
    if (Test-Path $out) { $resp = Get-Content $out -Raw -Encoding UTF8 }
    if ($resp -and $resp.Length -gt 260) { $resp = $resp.Substring(0, 260) }
    Write-Output ('MODEL=' + $model + '  HTTP=' + $code + '  RESP=' + $resp)
    if ($code -eq '200') {
        Write-Output 'PLAN-IMAGE-OK'
        break
    }
}
