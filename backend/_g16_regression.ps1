﻿# q16 参考答案修正后的回归验证：全对提交(29)与部分正确提交(30)各建只选 q16 的批改任务
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'
$script:Pass = 0
$script:Fail = 0

function Assert-True($name, $cond) {
    if ($cond) { $script:Pass++; Write-Host ("PASS  " + $name) -ForegroundColor Green }
    else { $script:Fail++; Write-Host ("FAIL  " + $name) -ForegroundColor Red }
}
function Read-BodyUtf8($response) {
    $response.RawContentStream.Position = 0
    $sr = New-Object IO.StreamReader($response.RawContentStream, [Text.Encoding]::UTF8)
    return $sr.ReadToEnd()
}
function Login-Account($account, $password) {
    $sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $body = [Text.Encoding]::UTF8.GetBytes(('{"account":"' + $account + '","password":"' + $password + '"}'))
    $resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body $body `
        -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
    $token = ((Read-BodyUtf8 $resp) | ConvertFrom-Json).data.token
    try { $null = Invoke-WebRequest -Uri ($base + '/api/v1/auth/me') -Method GET `
        -Headers @{ Authorization = "Bearer $token" } -WebSession $sess -UseBasicParsing } catch {}
    $csrf = ''
    foreach ($c in $sess.Cookies.GetCookies([Uri]$base)) { if ($c.Name -eq 'XSRF-TOKEN') { $csrf = $c.Value; break } }
    return @{ sess = $sess; token = $token; csrf = $csrf }
}
function Invoke-Api($ctx, $method, $path, $obj) {
    $headers = @{ Authorization = ('Bearer ' + $ctx.token) }
    if ($ctx.csrf) { $headers['X-CSRF-Token'] = $ctx.csrf }
    $body = $null
    if ($null -ne $obj) { $body = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Depth 8)) }
    try {
        $resp = Invoke-WebRequest -Uri ($base + $path) -Method $method -Body $body `
            -ContentType 'application/json; charset=utf-8' -Headers $headers -WebSession $ctx.sess -UseBasicParsing
        return @{ http = [int]$resp.StatusCode; json = ((Read-BodyUtf8 $resp) | ConvertFrom-Json) }
    } catch {
        $code = 0; $txt = ''
        if ($_.Exception.Response) {
            $code = [int]$_.Exception.Response.StatusCode
            $sr = New-Object IO.StreamReader($_.Exception.Response.GetResponseStream(), [Text.Encoding]::UTF8)
            $txt = $sr.ReadToEnd()
        } else { throw }
        $j = $null; try { $j = ($txt | ConvertFrom-Json) } catch {}
        return @{ http = $code; json = $j }
    }
}
function Wait-TaskFinal($teacherCtx, $taskId, $timeoutSec) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Invoke-Api $teacherCtx 'GET' ('/api/v1/teacher/grade-tasks/' + $taskId) $null
        if ($r.http -eq 200 -and $r.json.data.status -in @('COMPLETED', 'PARTIAL', 'FAILED', 'APPLIED')) { return $r.json.data }
        Start-Sleep -Seconds 3
    }
    return $null
}
function Num($v) { if ($null -eq $v) { return -1 } return [double]$v }

$teacher = Login-Account 'tg_teacher1' 'TgTest2026'
Assert-True 'Q16-0 教师登录成功' ($null -ne $teacher.token)

# 全对提交 29：q16 答案「两式相加得 2x = 6，解得 x = 3；代入得 y = 2」——修正后参考答案一致 → 应满分且点评不再提笔误
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @(29); questionIds = @(16) }
$tidA = @($r.json.data.taskIds)[0]
Assert-True ('Q16-1 创建全对提交批改任务 http=' + $r.http + ' taskId=' + $tidA) ($r.http -eq 200 -and $tidA -gt 0)
$tvA = Wait-TaskFinal $teacher $tidA 180
Assert-True ('Q16-2 全对任务完成 status=' + $(if ($tvA) { $tvA.status } else { 'TIMEOUT' })) ($null -ne $tvA -and $tvA.status -eq 'COMPLETED')
$itA = @($tvA.items | Where-Object { $_.questionId -eq 16 })[0]
Write-Host ('  全对提交 q16: newScore=' + $itA.newScore + ' confidence=' + $itA.confidence)
Assert-True ('Q16-3 全对提交得满分 score=' + (Num $itA.newScore)) ((Num $itA.newScore) -ge 10)
$anaA = [string]$itA.analysis
Assert-True 'Q16-4 点评不再提示参考答案笔误' ($anaA -notmatch '疑似有误' -and $anaA -notmatch '笔误')
Write-Host '--- 全对提交 q16 点评 ---'
Write-Host $anaA

# 部分正确提交 30：q16 答案「两式相加得 2x = 6，解得 x = 3，但不会求 y」→ 按采分点应得部分分
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @(30); questionIds = @(16) }
$tidB = @($r.json.data.taskIds)[0]
Assert-True ('Q16-5 创建部分正确提交批改任务 http=' + $r.http + ' taskId=' + $tidB) ($r.http -eq 200 -and $tidB -gt 0)
$tvB = Wait-TaskFinal $teacher $tidB 180
Assert-True ('Q16-6 部分正确任务完成 status=' + $(if ($tvB) { $tvB.status } else { 'TIMEOUT' })) ($null -ne $tvB -and $tvB.status -eq 'COMPLETED')
$itB = @($tvB.items | Where-Object { $_.questionId -eq 16 })[0]
Write-Host ('  部分正确提交 q16: newScore=' + $itB.newScore + ' confidence=' + $itB.confidence)
Assert-True ('Q16-7 部分正确得部分分(0<score<10) 实际=' + (Num $itB.newScore)) ((Num $itB.newScore) -gt 0 -and (Num $itB.newScore) -lt 10)
$anaB = [string]$itB.analysis
Assert-True 'Q16-8 点评含扣分说明' ($anaB.Length -gt 10)
Write-Host '--- 部分正确提交 q16 点评 ---'
Write-Host $anaB

Write-Host ''
Write-Host ('========== 结果: PASS=' + $script:Pass + ' FAIL=' + $script:Fail + ' ==========')
