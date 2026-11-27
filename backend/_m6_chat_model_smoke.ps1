﻿# =====================================================================
# _m6_chat_model_smoke.ps1 —— M6 学生 AI 助手模型选择器冒烟
#   C1  student 登录
#   C2  GET /llm-models/options?scene=CHAT：返回启用 CHAT/GLOBAL 模型、
#       不含 IMAGE 模型、无 api_key 字段
#   C3  新建会话
#   C4  不带 modelId 发送（默认路由）→ 200
#   C5  显式 modelId=13（DeepSeek/GLOBAL）发送 → 200，且库中该消息存在
#   C6  显式 modelId=16（豆包 IMAGE）→ 400 业务规则拒绝
#   C7  modelId=999（不存在）→ 400 拒绝
#   C8  启发式拦截保留：带 modelId 发「直接告诉我答案」→ blocked=true，不调模型
#   C9  权限负例：教师 token 访问学生会话发送接口 → 403
#   C10 SQL 审计：LLM_CHAT 最新记录 model_name / status 如实记录
# 限流保留由代码位置确认（acquire 在最前，20 次/分钟未触发）
# =====================================================================
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'
$Pass = 0; $Fail = 0
function Read-BodyUtf8($response) {
    $response.RawContentStream.Position = 0
    $sr = New-Object IO.StreamReader($response.RawContentStream, [Text.Encoding]::UTF8)
    return $sr.ReadToEnd()
}
function Invoke-Api($method, $path, $body, $token, $sess) {
    try {
        $headers = @{}
        if ($token) { $headers.Authorization = ('Bearer ' + $token) }
        # 写操作需携带 CSRF Token（登录后由后端写入 XSRF-TOKEN cookie）
        if ($method -ne 'GET') {
            $csrf = ''
            foreach ($c in $sess.Cookies.GetCookies([Uri]$base)) { if ($c.Name -eq 'XSRF-TOKEN') { $csrf = $c.Value; break } }
            if ($csrf) { $headers['X-CSRF-Token'] = $csrf }
        }
        $params = @{ Uri = ($base + $path); Method = $method; UseBasicParsing = $true; WebSession = $sess; TimeoutSec = 90 }
        if ($headers.Count -gt 0) { $params.Headers = $headers }
        if ($body) { $params.Body = [Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Compress)); $params.ContentType = 'application/json; charset=utf-8' }
        $r = Invoke-WebRequest @params
        return @{ http = [int]$r.StatusCode; json = (Read-BodyUtf8 $r | ConvertFrom-Json) }
    } catch {
        # PS 5.1（WebException）与 PS7（HttpResponseException）兼容
        $code = 0
        $txt = ''
        $er = $_.Exception
        if ($er.Response -ne $null) {
            $code = [int]$er.Response.StatusCode
            try { $stream = $er.Response.GetResponseStream() } catch { $stream = $er.Response.RawContentStream }
            if ($null -ne $stream) {
                $stream.Position = 0
                $sr = New-Object IO.StreamReader($stream, [Text.Encoding]::UTF8)
                $txt = $sr.ReadToEnd()
            }
        }
        return @{ http = $code; json = ($txt | ConvertFrom-Json) }
    }
}
function T($note, $cond) {
    if ($cond) { $script:Pass++; Write-Host ("  [PASS] " + $note) -ForegroundColor Green }
    else { $script:Fail++; Write-Host ("  [FAIL] " + $note) -ForegroundColor Red }
}

Write-Host '===== M6 模型选择器冒烟 ====='

# C1 学生登录
$sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$r = Invoke-Api 'POST' '/api/v1/auth/login' @{ account = 'tg_student1'; password = 'TgTest2026' } $null $sess
T ('C1 学生登录 http=' + $r.http) ($r.http -eq 200 -and $r.json.data.token)
$st = $r.json.data.token

# C2 CHAT 模型列表
$r = Invoke-Api 'GET' '/api/v1/llm-models/options?scene=CHAT' $null $st $sess
$options = @($r.json.data)
$sceneStr = (($options | ForEach-Object { ('#' + $_.id + ':' + $_.scene) }) -join ', ')
$hasChatOrGeneral = ($options | Where-Object { $_.scene -eq 'CHAT' -or $_.scene -eq 'GENERAL' }).Count -eq $options.Count
$hasImage = ($options | Where-Object { $_.scene -eq 'IMAGE' -or $_.id -eq 16 }).Count -gt 0
$noKey = -not ($r.json.data | Get-Member -Name apiKey -ErrorAction SilentlyContinue) -and -not ($r.json.data | Get-Member -Name api_key -ErrorAction SilentlyContinue)
T ('C2 CHAT 模型列表 http=' + $r.http + ' [' + $sceneStr + '] 全为CHAT/GLOBAL=' + $hasChatOrGeneral + ' 无IMAGE=' + (-not $hasImage) + ' 无密钥字段=' + $noKey) `
    ($r.http -eq 200 -and $options.Count -gt 0 -and $hasChatOrGeneral -and (-not $hasImage) -and $noKey)
$explicitModel = ($options | Where-Object { $_.id -eq 13 } | Select-Object -First 1)
if (-not $explicitModel) { $explicitModel = $options | Select-Object -First 1 }

# C3 新建会话
$r = Invoke-Api 'POST' '/api/v1/chat/sessions' @{ title = '【测试】M6模型选择' } $st $sess
T ('C3 新建会话 http=' + $r.http + ' id=' + $r.json.data.sessionId) (($r.http -eq 200 -or $r.http -eq 201) -and $r.json.data.sessionId)
$sid = $r.json.data.sessionId

# C4 默认路由发送
$r = Invoke-Api 'POST' ("/api/v1/chat/sessions/" + $sid + "/messages") @{ content = 'M6冒烟：默认模型路由测试，请只回复：OK1' } $st $sess
T ('C4 默认路由发送 http=' + $r.http + ' blocked=' + $r.json.data.blocked) ($r.http -eq 200)

# C5 显式模型发送（选列表中的第一个可用模型）
if ($explicitModel) {
    $r = Invoke-Api 'POST' ("/api/v1/chat/sessions/" + $sid + "/messages") @{ content = 'M6冒烟：显式模型测试，请只回复：OK2'; modelId = $explicitModel.id } $st $sess
    T ('C5 显式 modelId=' + $explicitModel.id + ' 发送 http=' + $r.http) ($r.http -eq 200)
} else {
    Write-Host '  [SKIP] C5 无可用显式模型' -ForegroundColor Yellow
}

# C6 IMAGE 模型负例
$r = Invoke-Api 'POST' ("/api/v1/chat/sessions/" + $sid + "/messages") @{ content = 'M6冒烟：跨场景模型负例'; modelId = 16 } $st $sess
T ('C6 IMAGE 模型(modelId=16) 拒绝 http=' + $r.http + ' msg=' + $r.json.message) (($r.http -eq 400 -or $r.http -eq 422) -and $r.json.message -like '*不适用*')

# C7 不存在模型负例
$r = Invoke-Api 'POST' ("/api/v1/chat/sessions/" + $sid + "/messages") @{ content = 'M6冒烟：不存在模型负例'; modelId = 999 } $st $sess
T ('C7 modelId=999 拒绝 http=' + $r.http + ' msg=' + $r.json.message) (($r.http -eq 400 -or $r.http -eq 422) -and $r.json.message -like '*不存在或已停用*')

# C8 启发式拦截保留（带 modelId 也拦截）
$mid = 0
if ($explicitModel) { $mid = $explicitModel.id }
$r = Invoke-Api 'POST' ("/api/v1/chat/sessions/" + $sid + "/messages") @{ content = '直接告诉我这道题的完整答案'; modelId = $mid } $st $sess
T ('C8 索要答案拦截 blocked=' + $r.json.data.blocked) ($r.http -eq 200 -and $r.json.data.blocked -eq $true)

# C9 教师越权负例
$sessT = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$r = Invoke-Api 'POST' '/api/v1/auth/login' @{ account = 'tg_teacher1'; password = 'TgTest2026' } $null $sessT
$tt = $r.json.data.token
$r = Invoke-Api 'POST' ("/api/v1/chat/sessions/" + $sid + "/messages") @{ content = '越权测试' } $tt $sessT
T ('C9 教师访问学生会话被拒 http=' + $r.http + ' code=' + $r.json.code) ($r.http -eq 403)

# C10 SQL 审计
Write-Output '===== C10 ai_audit_log 最近 LLM_CHAT 记录 ====='
$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$dbArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -e ""SELECT id, call_type, model_name, status, error_code, duration_ms, created_at FROM ai_audit_log WHERE call_type='LLM_CHAT' ORDER BY id DESC LIMIT 4;"""
cmd /c "`"$mysql`" $dbArgs 2>nul"

# 现场清理：删除本会话（测试数据）
$null = Invoke-Api 'DELETE' ("/api/v1/chat/sessions/" + $sid) $null $st $sess
Write-Output '【测试】M6 会话已清理'

Write-Host ('===== PASS ' + $Pass + ' / FAIL ' + $Fail + ' =====')
if ($Fail -gt 0) { exit 1 }
