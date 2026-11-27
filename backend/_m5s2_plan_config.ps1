﻿# =====================================================================
# _m5s2_plan_config.ps1 —— 豆包模型 id=16 切换到 Agent Plan 专属网关
#   C1  base_url 改为 https://ark.cn-beijing.volces.com/api/plan/v3（密钥/模型名保留）
#   C2  管理端连接测试（走系统链路真实生成一张 1024x1024 测试图）
#   C3  教师端 status 验证 imageGenerationReady=true
# =====================================================================
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'
$planUrl = 'https://ark.cn-beijing.volces.com/api/plan/v3'

function Read-BodyUtf8($response) {
    $response.RawContentStream.Position = 0
    $sr = New-Object IO.StreamReader($response.RawContentStream, [Text.Encoding]::UTF8)
    return $sr.ReadToEnd()
}

$sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$body = [Text.Encoding]::UTF8.GetBytes('{"account":"admin","password":"Admin@2026"}')
$resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body $body `
    -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
$token = ((Read-BodyUtf8 $resp) | ConvertFrom-Json).data.token
$null = Invoke-WebRequest -Uri ($base + '/api/v1/auth/me') -Method GET -Headers @{ Authorization = "Bearer $token" } -WebSession $sess -UseBasicParsing
$csrf = ''
foreach ($c in $sess.Cookies.GetCookies([Uri]$base)) { if ($c.Name -eq 'XSRF-TOKEN') { $csrf = $c.Value; break } }
$headers = @{ Authorization = ('Bearer ' + $token); 'X-CSRF-Token' = $csrf }

# C1 更新 base_url（密钥留空=保留原值）
$resp = Invoke-WebRequest -Uri ($base + '/api/v1/admin/llm-models') -Method GET -Headers $headers -WebSession $sess -UseBasicParsing
$m = ((((Read-BodyUtf8 $resp) | ConvertFrom-Json).data) | Where-Object { $_.id -eq 16 }) | Select-Object -First 1
Write-Output ('当前 baseUrl=' + $m.baseUrl)
$payload = @{
    name = $m.name
    provider = $m.provider
    baseUrl = $planUrl
    modelId = $m.modelId
    scene = $m.scene
    apiKey = ''
    remark = $m.remark
} | ConvertTo-Json
$resp = Invoke-WebRequest -Uri ($base + '/api/v1/admin/llm-models/16') -Method PUT `
    -Body ([Text.Encoding]::UTF8.GetBytes($payload)) -ContentType 'application/json; charset=utf-8' `
    -Headers $headers -WebSession $sess -UseBasicParsing
$r = (Read-BodyUtf8 $resp) | ConvertFrom-Json
Write-Output ('C1 更新 baseUrl 结果：code=' + $r.code + ' message=' + $r.message)

# C2 系统链路连接测试（真实图像生成，最长 120 秒）
Write-Host '      正在通过系统链路真实生成测试图片（最长 120 秒）...'
$resp = Invoke-WebRequest -Uri ($base + '/api/v1/admin/llm-models/16/test') -Method POST `
    -Body ([Text.Encoding]::UTF8.GetBytes('{}')) -ContentType 'application/json; charset=utf-8' `
    -Headers $headers -WebSession $sess -UseBasicParsing
$t = ((Read-BodyUtf8 $resp) | ConvertFrom-Json).data
Write-Output ('C2 连接测试：success=' + $t.success + ' durationMs=' + $t.durationMs + ' message=' + $t.message)

# C3 教师端 status
$resp = Invoke-WebRequest -Uri ($base + '/api/v1/teacher/knowledge-graphs/status') -Method GET `
    -Headers @{ Authorization = ('Bearer ' + $token) } -WebSession $sess -UseBasicParsing
$s = ((Read-BodyUtf8 $resp) | ConvertFrom-Json).data
Write-Output ('C3 教师端 status：imageGenerationReady=' + $s.imageGenerationReady + ' imageModelConfigured=' + $s.imageModelConfigured + '（模型：' + $s.imageOptions[0].name + '）')
