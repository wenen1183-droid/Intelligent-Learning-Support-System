﻿# =====================================================================
# _g_verify.ps1 —— AI 批改简答题/填空题修复验证（V2.11）
# 第一部分：任务 14 失败项（截图中的 5 道主观题）逐项重试，验证恢复真实调用
# 第二部分：三个学生对作业 6 新提交三种答案（等价全对/部分正确/全错），
#           教师创建批改任务（现有触发方式），验证分数合理性与点评内容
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
    if ($null -ne $obj) { $body = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Depth 8)) }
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

function Wait-TaskFinal($teacherCtx, $taskId, $timeoutSec) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        $r = Invoke-Api $teacherCtx 'GET' ('/api/v1/teacher/grade-tasks/' + $taskId) $null
        if ($r.http -eq 200 -and $r.json.data.status -in @('COMPLETED', 'PARTIAL', 'FAILED', 'APPLIED')) {
            return $r.json.data
        }
        Start-Sleep -Seconds 3
    }
    return $null
}

function Get-ItemOf($taskView, $questionId) {
    return @($taskView.items | Where-Object { $_.questionId -eq $questionId })[0]
}

$teacher = Login-Account 'tg_teacher1' 'TgTest2026'
Assert-True 'V0 教师登录成功' ($null -ne $teacher.token)
$stu1 = Login-Account 'tg_student1' 'TgTest2026'
$stu2 = Login-Account 'tg_student2' 'TgTest2026'
$stu3 = Login-Account 'tg_student3' 'TgTest2026'
Assert-True 'V0b 三个学生登录成功' ($null -ne $stu1.token -and $null -ne $stu2.token -and $null -ne $stu3.token)

# ============ 第一部分：任务 14 失败项逐项重试（现有触发方式） ============
$failedItems = @(48, 50, 51, 52, 54)   # q12/q14/q15/q16/q18（填空×3 + 简答×2）
$retryScores = @{}
foreach ($itemId in $failedItems) {
    $r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/grade-tasks/items/' + $itemId + '/retry') $null
    Assert-True ('R-重试入口 itemId=' + $itemId + ' http=' + $r.http) ($r.http -eq 200 -and $r.json.code -eq 0)
    $tv = Wait-TaskFinal $teacher 14 180
    Assert-True ('R-任务14终态 status=' + $(if ($tv) { $tv.status } else { 'TIMEOUT' })) ($null -ne $tv -and $tv.status -in @('COMPLETED', 'PARTIAL'))
}
$tv14 = Wait-TaskFinal $teacher 14 30
$allDone = $true
foreach ($qid in @(12, 14, 15, 16, 18)) {
    $it = Get-ItemOf $tv14 $qid
    if ($null -eq $it -or $it.status -ne 'DONE') { $allDone = $false }
    $retryScores[$qid] = $it.score
    Write-Host ("  任务14 q{0}: status={1} score={2} confidence={3}" -f $qid, $it.status, $it.score, $it.confidence)
}
Assert-True 'R-失败5项全部重试成功（DONE）' $allDone
# 提交19答案全对：q12/q14/q18 填空与参考一致、q15 简答全对 → 应满分
Assert-True ('R-重试后全对题得满分 q12=' + $retryScores[12] + ' q14=' + $retryScores[14] + ' q15=' + $retryScores[15] + ' q18=' + $retryScores[18]) `
    ([double]$retryScores[12] -ge 10 -and [double]$retryScores[14] -ge 10 -and [double]$retryScores[15] -ge 9 -and [double]$retryScores[18] -ge 10)
# q16 学生过程写错一步（2x=5 应为 2x=6）但结论 x=3,y=2 正确 → 应得部分分或满分且 analysis 说明
$it16 = Get-ItemOf $tv14 16
Assert-True ('R-q16 过程小错结论对得合理分 score=' + $it16.score) ([double]$it16.score -ge 6 -and [double]$it16.score -le 10)
Write-Host '--- q16 点评（应含采分点/扣分说明）---'
Write-Host $it16.analysis

# ============ 第二部分：三种答案新提交验证（等价全对 / 部分正确 / 全错） ============
$AID = 6
$r = Invoke-Api $teacher 'GET' ('/api/v1/assignments/' + $AID) $null
$items = @($r.json.data.items)

function Submit-Mode($stuCtx, $mode) {
    $r = Invoke-Api $stuCtx 'POST' ('/api/v1/assignments/' + $AID + '/submissions') @{}
    $sid = $r.json.data.submissionId
    $answers = @()
    foreach ($it in $items) {
        $ans = ''; $ansType = 'TEXT'
        switch ($it.questionType) {
            'SINGLE_CHOICE' { $ansType = 'OPTION'; if ($mode -eq 'equiv') { $ans = $it.answer } else { $ans = 'Z' } }
            'TRUE_FALSE' { if ($mode -eq 'equiv') { $ans = $it.answer } else { $ans = '对' } }
            'FILL_BLANK' {
                switch ([int]$it.questionId) {
                    12 { if ($mode -eq 'equiv') { $ans = '25.0' } elseif ($mode -eq 'partial') { $ans = '24' } else { $ans = '不知道' } }
                    14 { if ($mode -eq 'equiv') { $ans = '7' } elseif ($mode -eq 'partial') { $ans = 'x = 8' } else { $ans = '无解' } }
                    18 { if ($mode -eq 'equiv') { $ans = '35 平方厘米' } elseif ($mode -eq 'partial') { $ans = '30' } else { $ans = '0' } }
                }
            }
            'SHORT_ANSWER' {
                switch ([int]$it.questionId) {
                    15 {
                        if ($mode -eq 'equiv') { $ans = '两边同时减去 3，得 9x = 99；两边同时除以 9，得 x = 11。' }
                        elseif ($mode -eq 'partial') { $ans = '两边同时减去 3，得 9x = 99。后面不会做了。' }
                        else { $ans = '移项得 x = 102 + 3 = 105。' }
                    }
                    16 {
                        if ($mode -eq 'equiv') { $ans = '两式相加得 2x = 6，解得 x = 3；把 x = 3 代入 x + y = 5，得 y = 2。' }
                        elseif ($mode -eq 'partial') { $ans = '两式相加得 2x = 6，解得 x = 3，但我不会求 y。' }
                        else { $ans = '两个方程相减就没有未知数了，所以方程组无解。' }
                    }
                }
            }
        }
        $answers += @{ questionId = [long]$it.questionId; answerType = $ansType; studentAnswer = $ans }
    }
    $r = Invoke-Api $stuCtx 'POST' ('/api/v1/submissions/' + $sid + '/submit') @{ answers = $answers }
    return @{ sid = $sid; code = $r.json.code }
}

$sEquiv = Submit-Mode $stu1 'equiv'
$sPart = Submit-Mode $stu2 'partial'
$sWrong = Submit-Mode $stu3 'wrong'
Assert-True ('S1 等价全对提交 sid=' + $sEquiv.sid) ($null -ne $sEquiv.sid -and $sEquiv.code -eq 0)
Assert-True ('S1b 部分正确提交 sid=' + $sPart.sid) ($null -ne $sPart.sid -and $sPart.code -eq 0)
Assert-True ('S1c 全错提交 sid=' + $sWrong.sid) ($null -ne $sWrong.sid -and $sWrong.code -eq 0)

# 教师创建批改任务（现有触发方式：勾选 5 道主观题，批量批改三份提交）
$subjectiveQids = @(12, 14, 15, 16, 18)
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @($sEquiv.sid, $sPart.sid, $sWrong.sid); questionIds = $subjectiveQids }
$taskIds = @($r.json.data.taskIds)
Assert-True ('S2 批量创建3个批改任务 count=' + $taskIds.Count) ($r.http -eq 200 -and $taskIds.Count -eq 3)

$views = @()
for ($i = 0; $i -lt 3; $i++) {
    $tv = Wait-TaskFinal $teacher $taskIds[$i] 240
    Assert-True ('S3 任务' + $taskIds[$i] + ' 完成 status=' + $(if ($tv) { $tv.status } else { 'TIMEOUT' })) ($null -ne $tv -and $tv.status -in @('COMPLETED', 'PARTIAL'))
    $views += $tv
}
$tvEquiv = $views[0]; $tvPart = $views[1]; $tvWrong = $views[2]

# --- 等价全对：填空等价形式（25.0 / 7 / 35 平方厘米）应满分，简答全对满分 ---
$eq12 = Get-ItemOf $tvEquiv 12; $eq14 = Get-ItemOf $tvEquiv 14; $eq18 = Get-ItemOf $tvEquiv 18
$eq15 = Get-ItemOf $tvEquiv 15; $eq16 = Get-ItemOf $tvEquiv 16
Write-Host ("  等价全对得分: q12={0} q14={1} q18={2} q15={3} q16={4}" -f $eq12.score, $eq14.score, $eq18.score, $eq15.score, $eq16.score)
Assert-True ('S4 填空等价答案满分 25.0=' + $eq12.score + ' 7=' + $eq14.score + ' 35平方厘米=' + $eq18.score) `
    ([double]$eq12.score -ge 10 -and [double]$eq14.score -ge 10 -and [double]$eq18.score -ge 10)
Assert-True ('S5 简答全对满分 q15=' + $eq15.score + ' q16=' + $eq16.score) `
    ([double]$eq15.score -ge 9 -and [double]$eq16.score -ge 9)

# --- 部分正确：简答只答对一半得部分分，填空错 0 分 ---
$pa15 = Get-ItemOf $tvPart 15; $pa16 = Get-ItemOf $tvPart 16
$pa12 = Get-ItemOf $tvPart 12; $pa14 = Get-ItemOf $tvPart 14; $pa18 = Get-ItemOf $tvPart 18
Write-Host ("  部分正确得分: q15={0} q16={1} q12={2} q14={3} q18={4}" -f $pa15.score, $pa16.score, $pa12.score, $pa14.score, $pa18.score)
Assert-True ('S6 简答部分正确得部分分(0<score<10) q15=' + $pa15.score + ' q16=' + $pa16.score) `
    ([double]$pa15.score -gt 0 -and [double]$pa15.score -lt 10 -and [double]$pa16.score -gt 0 -and [double]$pa16.score -lt 10)
Assert-True ('S7 部分提交填空错误0分 q12=' + $pa12.score + ' q14=' + $pa14.score + ' q18=' + $pa18.score) `
    ([double]$pa12.score -le 2 -and [double]$pa14.score -le 2 -and [double]$pa18.score -le 2)

# --- 全错：主观题 0 分或极低分，analysis 含扣分原因与改进建议 ---
$wr15 = Get-ItemOf $tvWrong 15; $wr16 = Get-ItemOf $tvWrong 16
$wr12 = Get-ItemOf $tvWrong 12; $wr14 = Get-ItemOf $tvWrong 14; $wr18 = Get-ItemOf $tvWrong 18
Write-Host ("  全错得分: q15={0} q16={1} q12={2} q14={3} q18={4}" -f $wr15.score, $wr16.score, $wr12.score, $wr14.score, $wr18.score)
Assert-True ('S8 全错简答得0分或极低分 q15=' + $wr15.score + ' q16=' + $wr16.score) `
    ([double]$wr15.score -le 2 -and [double]$wr16.score -le 2)
Assert-True ('S9 全错填空0分 q12=' + $wr12.score + ' q14=' + $wr14.score + ' q18=' + $wr18.score) `
    ([double]$wr12.score -le 2 -and [double]$wr14.score -le 2 -and [double]$wr18.score -le 2)

# --- 点评内容人工审阅输出 ---
Write-Host ''
Write-Host '===== 点评内容审阅（部分正确 q15 / 全错 q15 / 全错 q16）====='
Write-Host ('[部分正确 q15 score=' + $pa15.score + '] ' + $pa15.analysis)
Write-Host ''
Write-Host ('[全错 q15 score=' + $wr15.score + '] ' + $wr15.analysis)
Write-Host ''
Write-Host ('[全错 q16 score=' + $wr16.score + '] ' + $wr16.analysis)
Write-Host ''
Write-Host ('[等价 q14 点评 score=' + $eq14.score + '] ' + $eq14.analysis)

# ============ 审计核验 ============
Write-Host ''
Write-Host '===== 最近 LLM_GRADE 审计 ====='
& 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe' '--host=127.0.0.1' '-uapp_smart_tutor' '-p31994699' 'smart_tutor_at' '--default-character-set=utf8mb4' '-e' "SELECT id, call_type, model_name, status, error_code, duration_ms, created_at FROM ai_audit_log WHERE call_type='LLM_GRADE' ORDER BY id DESC LIMIT 22;"

Write-Host ''
Write-Host ('========== 结果: PASS=' + $script:Pass + ' FAIL=' + $script:Fail + ' ==========')
