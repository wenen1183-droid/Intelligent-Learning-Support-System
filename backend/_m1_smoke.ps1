# =====================================================================
# _m1_smoke.ps1 —— V2.11 M1 统一大模型调用管理机制 冒烟测试 (v2 修正版)
# 修正：响应体按 UTF-8 读流；会话创建 201/data.sessionId；401 空响应体仅断言状态码
# 覆盖：权限(401/403)、CRUD、启停、全局默认、连接测试(真实请求)、
#       Mock 回退回归、场景路由生效。测试数据仅限 m1_ 前缀账号与 M1 前缀模型。
# =====================================================================
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'
$script:Pass = 0
$script:Fail = 0
$script:LastBody = ''

function Read-BodyUtf8($response) {
    if ($null -eq $response) { return '' }
    if ($response.RawContentStream) {
        $response.RawContentStream.Position = 0
        $sr = New-Object IO.StreamReader($response.RawContentStream, [Text.Encoding]::UTF8)
        return $sr.ReadToEnd()
    }
    return [string]$response.Content
}

function Assert-True($name, $cond) {
    if ($cond) { $script:Pass++; Write-Host ("PASS  " + $name) -ForegroundColor Green }
    else {
        $script:Fail++
        Write-Host ("FAIL  " + $name + "  [lastBody=" + $script:LastBody.Substring(0, [Math]::Min(200, $script:LastBody.Length)) + "]") -ForegroundColor Red
    }
}

function New-WebSession() { New-Object Microsoft.PowerShell.Commands.WebRequestSession }

function Login-Account($account, $password) {
    $sess = New-WebSession
    $body = [Text.Encoding]::UTF8.GetBytes(('{"account":"' + $account + '","password":"' + $password + '"}'))
    $resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body $body `
        -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
    $token = ((Read-BodyUtf8 $resp) | ConvertFrom-Json).data.token
    try { $null = Invoke-WebRequest -Uri ($base + '/api/v1/auth/me') -Method GET `
        -Headers @{ Authorization = "Bearer $token" } -WebSession $sess -UseBasicParsing } catch {}
    $csrf = ''
    foreach ($c in $sess.Cookies.GetCookies([Uri]$base)) {
        if ($c.Name -eq 'XSRF-TOKEN') { $csrf = $c.Value; break }
    }
    return @{ sess = $sess; token = $token; csrf = $csrf }
}

function Invoke-Api($ctx, $method, $path, $obj) {
    $headers = @{ Authorization = ('Bearer ' + $ctx.token) }
    if ($ctx.csrf) { $headers['X-CSRF-Token'] = $ctx.csrf }
    $body = $null
    if ($null -ne $obj) { $body = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Depth 5)) }
    try {
        $resp = Invoke-WebRequest -Uri ($base + $path) -Method $method -Body $body `
            -ContentType 'application/json; charset=utf-8' -Headers $headers -WebSession $ctx.sess -UseBasicParsing
        $text = Read-BodyUtf8 $resp
        $script:LastBody = $text
        return @{ http = [int]$resp.StatusCode; json = ($text | ConvertFrom-Json) }
    } catch {
        $code = 0; $txt = ''
        if ($_.Exception.Response) {
            $code = [int]$_.Exception.Response.StatusCode
            $stream = $_.Exception.Response.GetResponseStream()
            $sr = New-Object IO.StreamReader($stream, [Text.Encoding]::UTF8)
            $txt = $sr.ReadToEnd()
        } else { throw }
        $script:LastBody = $txt
        $j = $null
        try { $j = ($txt | ConvertFrom-Json) } catch {}
        return @{ http = $code; json = $j }
    }
}

# ---------- S1 管理员登录 ----------
$admin = Login-Account 'admin' 'Admin@2026'
Assert-True 'S1 管理员登录成功' ($null -ne $admin.token)

# ---------- S2 未认证访问管理接口 → 401（安全过滤器返回空体） ----------
$r = Invoke-Api @{ sess = (New-WebSession); token = ''; csrf = '' } 'GET' '/api/v1/admin/llm-models' $null
Assert-True 'S2 未认证访问管理接口被拒绝(401)' ($r.http -eq 401)

# ---------- S3 建测试师生账号；教师(非ADMIN)访问管理接口 → 403/40301 ----------
$r = Invoke-Api $admin 'POST' '/api/v1/admin/users' @{ account = 'm1_teacher1'; realName = 'M1测试教师'; role = 'TEACHER'; initialPassword = 'M1test123'; classIds = @(1) }
Assert-True 'S3a 创建测试教师 m1_teacher1' ($r.http -in 200, 201)
$r = Invoke-Api $admin 'POST' '/api/v1/admin/users' @{ account = 'm1_student1'; realName = 'M1测试学生'; role = 'STUDENT'; initialPassword = 'M1test123'; classIds = @(1) }
Assert-True 'S3b 创建测试学生 m1_student1' ($r.http -in 200, 201)
$teacher = Login-Account 'm1_teacher1' 'M1test123'
$r = Invoke-Api $teacher 'GET' '/api/v1/admin/llm-models' $null
Assert-True 'S3c 教师访问管理接口被拒绝(403/40301)' ($r.http -eq 403 -and $r.json.code -eq 40301)

# ---------- S4 Mock 回退回归：无模型配置时学生聊天 ----------
$student = Login-Account 'm1_student1' 'M1test123'
$r = Invoke-Api $student 'POST' '/api/v1/chat/sessions' @{ title = 'M1冒烟会话' }
Assert-True 'S4a 创建聊天会话(201/data.sessionId)' ($r.http -eq 201 -and $r.json.data.sessionId -gt 0)
$chatId = $r.json.data.sessionId
$r = Invoke-Api $student 'POST' ("/api/v1/chat/sessions/$chatId/messages") @{ content = '老师好，这道题的思路我不太明白' }
Assert-True 'S4b 学生发送消息(无模型配置→Mock)' ($r.http -eq 200)
Start-Sleep -Seconds 1
$r = Invoke-Api $student 'GET' "/api/v1/chat/sessions/$chatId/messages?page=1&size=20" $null
$assistantMsg = @($r.json.data.list | Where-Object { $_.role -eq 'ASSISTANT' })[0]
Assert-True 'S4c Mock 回复含 [DEMO-MODE] 标记(既有行为不变)' ($null -ne $assistantMsg -and $assistantMsg.content.Contains('[DEMO-MODE]'))

# ---------- S5 新增模型 A（scene=CHAT，无效地址） ----------
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{ name = 'M1聊天模型'; provider = 'openai-compatible'; baseUrl = 'https://api.invalid.example-m1.com/v1'; apiKey = 'sk-m1-test-key-1234567890abcdef'; modelId = 'm1-test-chat-model'; scene = 'CHAT'; remark = 'M1冒烟测试' }
Assert-True 'S5a 新增模型A(scene=CHAT)' ($r.http -eq 200 -and $r.json.data.id -gt 0)
$modelA = $r.json.data.id

# ---------- S6 列表脱敏 ----------
$r = Invoke-Api $admin 'GET' '/api/v1/admin/llm-models' $null
$itemA = @($r.json.data | Where-Object { $_.id -eq $modelA })[0]
Assert-True 'S6a 列表返回模型A' ($null -ne $itemA)
Assert-True 'S6b API Key 已脱敏(含****且非明文)' ($itemA.apiKeyMasked.Contains('****') -and -not $itemA.apiKeyMasked.Contains('sk-m1-test-key-1234567890abcdef'))

# ---------- S7 参数/规则校验 ----------
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{ name = 'M1聊天模型'; provider = 'openai-compatible'; baseUrl = 'https://x.example.com/v1'; apiKey = 'sk-x'; modelId = 'x'; scene = 'CHAT' }
Assert-True 'S7a 重名新增被拒(409/40901)' ($r.http -eq 409 -and $r.json.code -eq 40901)
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{ name = 'M1坏供应商'; provider = 'foo'; baseUrl = 'https://x.example.com/v1'; apiKey = 'sk-x'; modelId = 'x'; scene = 'CHAT' }
Assert-True 'S7b 不支持的供应商被拒(422/42201)' ($r.http -eq 422 -and $r.json.code -eq 42201)
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{ name = 'M1坏场景'; provider = 'openai-compatible'; baseUrl = 'https://x.example.com/v1'; apiKey = 'sk-x'; modelId = 'x'; scene = 'NOPE' }
Assert-True 'S7c 非法场景被拒(422/42201)' ($r.http -eq 422 -and $r.json.code -eq 42201)
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{ name = 'M1缺地址'; provider = 'openai-compatible'; baseUrl = 'ftp://x'; apiKey = 'sk-x'; modelId = 'x'; scene = 'CHAT' }
Assert-True 'S7d 非法 baseUrl 被拒(422/42201)' ($r.http -eq 422 -and $r.json.code -eq 42201)
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{ provider = 'openai-compatible'; baseUrl = 'https://x.example.com/v1'; apiKey = 'sk-x'; modelId = 'x'; scene = 'CHAT' }
Assert-True 'S7e 缺少名称被拒(400/40001)' ($r.http -eq 400 -and $r.json.code -eq 40001)

# ---------- S8 编辑(Key 留空保留原值) ----------
$r = Invoke-Api $admin 'PUT' ("/api/v1/admin/llm-models/$modelA") @{ name = 'M1聊天模型改'; provider = 'openai-compatible'; baseUrl = 'https://api.invalid.example-m1.com/v1'; apiKey = ''; modelId = 'm1-test-chat-model'; scene = 'CHAT'; remark = 'M1冒烟测试-改' }
Assert-True 'S8a 编辑模型A成功' ($r.http -eq 200)
$r = Invoke-Api $admin 'GET' '/api/v1/admin/llm-models' $null
$itemA = @($r.json.data | Where-Object { $_.id -eq $modelA })[0]
Assert-True 'S8b 编辑后名称已更新' ($null -ne $itemA -and $itemA.name -eq 'M1聊天模型改')
Assert-True 'S8c Key 留空时保留原值(脱敏值不变)' ($null -ne $itemA -and $itemA.apiKeyMasked -eq 'sk****cdef')

# ---------- S9 options 接口（启用中才出现） ----------
$r = Invoke-Api $student 'GET' '/api/v1/llm-models/options?scene=CHAT' $null
$optHit = @($r.json.data | Where-Object { $_.id -eq $modelA })
Assert-True 'S9a 学生可获取 CHAT 场景选项(含模型A)' ($r.http -eq 200 -and $optHit.Count -eq 1)
Assert-True 'S9b options 不含密钥字段' ((@($r.json.data) | ConvertTo-Json -Depth 5) -notmatch 'apiKey')

# ---------- S10 启停 ----------
$r = Invoke-Api $admin 'PUT' ("/api/v1/admin/llm-models/$modelA/enabled") @{ enabled = $false }
Assert-True 'S10a 停用模型A' ($r.http -eq 200)
$r = Invoke-Api $student 'GET' '/api/v1/llm-models/options?scene=CHAT' $null
Assert-True 'S10b 停用后 options 不再返回模型A' ((@($r.json.data) | Where-Object { $_.id -eq $modelA }).Count -eq 0)
$r = Invoke-Api $admin 'PUT' ("/api/v1/admin/llm-models/$modelA/enabled") @{ enabled = $true }
Assert-True 'S10c 重新启用模型A' ($r.http -eq 200)

# ---------- S11 全局默认唯一性 ----------
$r = Invoke-Api $admin 'PUT' ("/api/v1/admin/llm-models/$modelA/default") $null
Assert-True 'S11a 模型A设为默认' ($r.http -eq 200)
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{ name = 'M1通用模型'; provider = 'openai-compatible'; baseUrl = 'https://api.invalid.example-m1.com/v1'; apiKey = 'sk-m1-gen-key-0987654321'; modelId = 'm1-test-general-model'; scene = 'GENERAL' }
Assert-True 'S11b 新增模型B(GENERAL)' ($r.http -eq 200 -and $r.json.data.id -gt 0)
$modelB = $r.json.data.id
$r = Invoke-Api $admin 'PUT' ("/api/v1/admin/llm-models/$modelB/default") $null
Assert-True 'S11c 模型B设为默认' ($r.http -eq 200)
$r = Invoke-Api $admin 'GET' '/api/v1/admin/llm-models' $null
$defaults = @($r.json.data | Where-Object { $_.isDefault -eq 1 })
Assert-True 'S11d 全表默认唯一(仅B)' ($defaults.Count -eq 1 -and $defaults[0].id -eq $modelB)

# ---------- S12 连接测试（真实请求无效地址 → 如实失败） ----------
$r = Invoke-Api $admin 'POST' ("/api/v1/admin/llm-models/$modelA/test") $null
Assert-True 'S12a 连接测试返回结果' ($r.http -eq 200 -and $null -ne $r.json.data)
Assert-True 'S12b 无效地址如实返回 success=false' ($r.json.data.success -eq $false)
Assert-True 'S12c 失败原因非空且不含密钥' ($r.json.data.message.Length -gt 0 -and ($r.json.data.message -notmatch 'sk-m1'))
Write-Host ("      连接测试消息: " + $r.json.data.message)

# ---------- S13 场景路由生效：CHAT 场景模型启用后聊天走真实调用 ----------
$r = Invoke-Api $student 'POST' ("/api/v1/chat/sessions/$chatId/messages") @{ content = '那第一步应该怎么想呢' }
Assert-True 'S13 场景模型启用后聊天走真实调用(502/50201)' ($r.http -eq 502 -and $r.json.code -eq 50201)

# ---------- S14 删除模型后恢复 Mock 回退 ----------
$r = Invoke-Api $admin 'DELETE' ("/api/v1/admin/llm-models/$modelA")
Assert-True 'S14a 删除模型A' ($r.http -eq 200)
$r = Invoke-Api $admin 'DELETE' ("/api/v1/admin/llm-models/$modelB")
Assert-True 'S14b 删除模型B' ($r.http -eq 200)
$r = Invoke-Api $student 'POST' ("/api/v1/chat/sessions/$chatId/messages") @{ content = '明白了，谢谢老师' }
Assert-True 'S14c 删除后聊天恢复 Mock(200)' ($r.http -eq 200)
Start-Sleep -Seconds 1
$r = Invoke-Api $student 'GET' "/api/v1/chat/sessions/$chatId/messages?page=1&size=50" $null
$assistantMsg = @($r.json.data.list | Where-Object { $_.role -eq 'ASSISTANT' }) | Select-Object -Last 1
Assert-True 'S14d 恢复 Mock 回复含 [DEMO-MODE]' ($null -ne $assistantMsg -and $assistantMsg.content.Contains('[DEMO-MODE]'))

# ---------- 汇总 ----------
Write-Host ''
Write-Host ("=== M1 冒烟结果: PASS=$script:Pass FAIL=$script:Fail ===")
if ($script:Fail -gt 0) { exit 1 } else { exit 0 }
