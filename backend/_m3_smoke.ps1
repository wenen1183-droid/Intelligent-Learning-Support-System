# =====================================================================
# _m3_smoke.ps1 —— V2.11 M3 删除教师端待复核模块 冒烟测试
# 覆盖：review-tasks 接口已删除(404)、错题本保留、完整提交→批改→GRADED
#       （mock 批改低置信度场景，此前会进 REVIEWING，现应直接 GRADED）、
#       复核字段不再下发。测试数据仅限 m3_ 前缀账号及其提交记录。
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

# ---------- S2 已删除的复核接口 → 404（无 controller 映射） ----------
$r = Invoke-Api $admin 'GET' '/api/v1/review-tasks' $null
Assert-True 'S2 GET /review-tasks 已删除(404)' ($r.http -eq 404)

# ---------- S3 创建 m3 测试学生（班级 1 有已发布作业；已存在视为通过） ----------
$created = $false
$r = Invoke-Api $admin 'POST' '/api/v1/admin/users' @{ account = 'm3_student1'; realName = 'M3测试学生'; role = 'STUDENT'; initialPassword = 'M3test123'; classIds = @(1) }
if ($r.http -eq 200 -or $r.http -eq 201) { $created = $true }
if (-not $created -and $r.json -and $r.json.message -match '已存在|exist') { $created = $true }
Assert-True 'S3 创建(或已存在) m3_student1' $created

# ---------- S4 学生登录 ----------
$stu = Login-Account 'm3_student1' 'M3test123'
Assert-True 'S4 m3_student1 登录成功' ($null -ne $stu.token)

# ---------- S5 学生查看作业详情 ----------
$r = Invoke-Api $stu 'GET' '/api/v1/assignments/1' $null
Assert-True 'S5 作业详情可访问' ($r.http -eq 200)

# ---------- S6 创建作答（题目清单从提交详情获取，attemptNo 由后端自增） ----------
$r = Invoke-Api $stu 'POST' '/api/v1/assignments/1/submissions' @{}
Assert-True 'S6 创建作答' ($r.http -eq 200 -or $r.http -eq 201)
$submissionId = $r.json.data.submissionId
Assert-True ('S6b submissionId=' + $submissionId) ($null -ne $submissionId)

$r = Invoke-Api $stu 'GET' ("/api/v1/submissions/" + $submissionId) $null
$questionIds = @($r.json.data.items | ForEach-Object { $_.questionId })
Assert-True ('S6c 题目非空(' + $questionIds.Count + '题)') ($questionIds.Count -gt 0 -and $null -ne $questionIds[0])

# ---------- S7 提交（主观答案触发 mock AI 批改低置信度） ----------
$answers = @()
foreach ($qid in $questionIds) { $answers += @{ questionId = $qid; answerType = 'TEXT'; studentAnswer = 'M3 测试作答：函数的单调性分析' } }
$r = Invoke-Api $stu 'POST' ("/api/v1/submissions/" + $submissionId + "/submit") @{ answers = $answers }
Assert-True 'S7 提交作业(202)' ($r.http -eq 200 -or $r.http -eq 202)

# ---------- S8 等待异步批改 → 状态 GRADED（此前低置信度会 REVIEWING） ----------
Start-Sleep -Seconds 6
$r = Invoke-Api $stu 'GET' ("/api/v1/submissions/" + $submissionId) $null
$status = $r.json.data.status
Assert-True ('S8 批改后状态 GRADED(实际=' + $status + ')') ($status -eq 'GRADED')

# ---------- S9 复核字段不再下发 ----------
$hasReviewFields = $false
foreach ($it in $r.json.data.items) {
    $props = $it.PSObject.Properties.Name
    if ($props -contains 'reviewStatus' -or $props -contains 'reviewedScore' -or $props -contains 'reviewedComment') { $hasReviewFields = $true }
}
Assert-True 'S9 提交详情无复核字段' (-not $hasReviewFields)

# ---------- S10 错题本保留（得分 0 < 满分应出现错题） ----------
$r = Invoke-Api $stu 'GET' '/api/v1/me/wrong-questions?page=1&size=10' $null
Assert-True 'S10 错题本接口正常(200)' ($r.http -eq 200 -and $r.json.code -eq 0)
Assert-True ('S10b 错题数>0(实际=' + $r.json.data.total + ')') ($r.json.data.total -gt 0)

# ---------- S11 教师重新批改仅允许 GRADED 状态 ----------
$r = Invoke-Api $stu 'GET' ("/api/v1/submissions/" + $submissionId) $null
Assert-True 'S11 GRADED 提交详情可读' ($r.http -eq 200)

Write-Host ''
Write-Host ('===== M3 冒烟结果：PASS ' + $script:Pass + ' / FAIL ' + $script:Fail + ' =====')
Write-Host ('submissionId=' + $submissionId + '（清理用）')
if ($script:Fail -gt 0) { exit 1 } else { exit 0 }
