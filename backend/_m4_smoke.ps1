# =====================================================================
# _m4_smoke.ps1 —— V2.11 M4 题库可视化 AI 出题 + 批改可视化/人工调分 冒烟测试
# 覆盖：AI 出题预览(不入库)、勾选保存(APPROVED/VARIANT 溯源)、
#       教师批改详情(复核字段教师可见)、人工调分(总分重算/学生不可见/超满分拒绝)、
#       重新批改清除人工分。测试数据仅限 m4_ 前缀账号及其提交/生成的题目。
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
        Write-Host ("FAIL  " + $name + "  [lastBody=" + $script:LastBody.Substring(0, [Math]::Min(220, $script:LastBody.Length)) + "]") -ForegroundColor Red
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
    if ($null -ne $obj) { $body = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Depth 6)) }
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

# ---------- S1 管理员登录并创建 m4 教师/学生（已存在视为通过） ----------
$admin = Login-Account 'admin' 'Admin@2026'
Assert-True 'S1 管理员登录成功' ($null -ne $admin.token)
$r = Invoke-Api $admin 'POST' '/api/v1/admin/users' @{ account = 'm4_teacher1'; realName = 'M4测试教师'; role = 'TEACHER'; initialPassword = 'M4test123'; classIds = @(1) }
Assert-True 'S1b 创建(或已存在) m4_teacher1' ($r.http -eq 200 -or $r.http -eq 201 -or ($r.json -and $r.json.message -match '已存在|exist'))
$r = Invoke-Api $admin 'POST' '/api/v1/admin/users' @{ account = 'm4_student1'; realName = 'M4测试学生'; role = 'STUDENT'; initialPassword = 'M4test123'; classIds = @(1) }
Assert-True 'S1c 创建(或已存在) m4_student1' ($r.http -eq 200 -or $r.http -eq 201 -or ($r.json -and $r.json.message -match '已存在|exist'))

# ---------- S2 教师登录 ----------
$teacher = Login-Account 'm4_teacher1' 'M4test123'
Assert-True 'S2 教师登录成功' ($null -ne $teacher.token)

# ---------- S3 AI 出题预览（教师自建母题，mock 模式） ----------
$r = Invoke-Api $teacher 'POST' '/api/v1/questions' @{ subject = '数学'; questionType = 'SHORT_ANSWER'; stem = 'M4 冒烟母题：求函数导数测试'; answer = '测试答案'; difficulty = 3; visibility = 'PRIVATE' }
$motherId = $r.json.data.id
Assert-True ('S3 创建母题 id=' + $motherId) ($null -ne $motherId)
$r = Invoke-Api $teacher 'POST' '/api/v1/questions/ai-generate/preview' @{ sourceQuestionId = $motherId; count = 2; difficultyRange = @{ min = 1; max = 5 } }
Assert-True 'S3 预览接口 200' ($r.http -eq 200 -and $r.json.code -eq 0)
$drafts = @($r.json.data.drafts)
Assert-True ('S3b 生成草稿 ' + $drafts.Count + ' 道(不入库)') ($drafts.Count -ge 1)
Assert-True 'S3c 演示模式标记 demoMode=true' ($r.json.data.demoMode -eq $true)
Assert-True 'S3d 草稿含题干/难度' ($null -ne $drafts[0].stem -and $null -ne $drafts[0].difficulty)

# ---------- S4 勾选保存（1 道） ----------
$saveItems = @()
$saveItems += @{
    subject = $drafts[0].subject
    questionType = $drafts[0].questionType
    stem = '[M4冒烟] ' + $drafts[0].stem
    options = @()
    answer = $drafts[0].answer
    difficulty = $drafts[0].difficulty
}
$r = Invoke-Api $teacher 'POST' '/api/v1/questions/ai-generate/save' @{ items = $saveItems; sourceQuestionId = $motherId }
Assert-True 'S4 保存接口 200' ($r.http -eq 200 -and $r.json.code -eq 0)
$savedIds = @($r.json.data.ids)
Assert-True ('S4b 返回 ids=' + $savedIds.Count) ($savedIds.Count -eq 1)
$savedQuestionId = $savedIds[0]

# ---------- S5 手动输入母题预览（不入库） ----------
$r = Invoke-Api $teacher 'POST' '/api/v1/questions/ai-generate/preview' @{ source = @{ subject = '数学'; questionType = 'SHORT_ANSWER'; stem = 'M4 手动母题：求导函数测试'; options = $null; answer = '测试答案' }; count = 1 }
Assert-True 'S5 手动母题预览 200' ($r.http -eq 200 -and $r.json.code -eq 0 -and @($r.json.data.drafts).Count -ge 1)

# ---------- S6 学生提交作业 → GRADED ----------
$stu = Login-Account 'm4_student1' 'M4test123'
Assert-True 'S6 学生登录成功' ($null -ne $stu.token)
$r = Invoke-Api $stu 'POST' '/api/v1/assignments/1/submissions' @{}
$submissionId = $r.json.data.submissionId
Assert-True 'S6b 创建作答' ($null -ne $submissionId)
$r = Invoke-Api $stu 'GET' ("/api/v1/submissions/" + $submissionId) $null
$questionIds = @($r.json.data.items | ForEach-Object { $_.questionId })
$answers = @()
foreach ($qid in $questionIds) { $answers += @{ questionId = $qid; answerType = 'TEXT'; studentAnswer = 'M4 冒烟作答' } }
$r = Invoke-Api $stu 'POST' ("/api/v1/submissions/" + $submissionId + "/submit") @{ answers = $answers }
Assert-True 'S6c 提交作业' ($r.http -eq 200 -or $r.http -eq 202)
Start-Sleep -Seconds 6
$r = Invoke-Api $stu 'GET' ("/api/v1/submissions/" + $submissionId) $null
Assert-True ('S6d 批改后 GRADED(实际=' + $r.json.data.status + ')') ($r.json.data.status -eq 'GRADED')
$totalBefore = $r.json.data.totalScore
$firstAnswerId = $r.json.data.items[0].answerId
$firstMax = $r.json.data.items[0].maxScore

# ---------- S7 学生侧看不到人工调分字段值（恒 null） ----------
$studentLeak = $false
foreach ($it in $r.json.data.items) {
    if ($null -ne $it.reviewedScore) { $studentLeak = $true }
}
Assert-True 'S7 学生侧 reviewedScore 恒 null' (-not $studentLeak)

# ---------- S8 教师查看批改详情（含 confidence/AI 点评） ----------
$r = Invoke-Api $teacher 'GET' ("/api/v1/submissions/" + $submissionId) $null
Assert-True 'S8 教师读取提交详情 200' ($r.http -eq 200 -and $r.json.code -eq 0)
Assert-True 'S8b 教师侧可见 confidence' ($null -ne $r.json.data.items[0].confidence)

# ---------- S9 教师人工调分（第一题调为满分的一半） ----------
$adjustTo = [Math]::Round($firstMax / 2, 1)
$r = Invoke-Api $teacher 'PUT' ("/api/v1/submissions/" + $submissionId + "/answers/" + $firstAnswerId + "/score") @{ score = $adjustTo; comment = 'M4 冒烟人工调分' }
Assert-True ('S9 调分接口 200（调为 ' + $adjustTo + '）') ($r.http -eq 200 -and $r.json.code -eq 0)

# ---------- S10 调分后教师详情：reviewedScore 生效、总分重算 ----------
$r = Invoke-Api $teacher 'GET' ("/api/v1/submissions/" + $submissionId) $null
$item = @($r.json.data.items | Where-Object { $_.answerId -eq $firstAnswerId })[0]
Assert-True ('S10 reviewedScore=' + $item.reviewedScore) ([double]$item.reviewedScore -eq [double]$adjustTo)
Assert-True 'S10b 总分已按人工分重算' ([double]$r.json.data.totalScore -ne [double]$totalBefore)

# ---------- S11 调分超满分 → 参数错误 ----------
$r = Invoke-Api $teacher 'PUT' ("/api/v1/submissions/" + $submissionId + "/answers/" + $firstAnswerId + "/score") @{ score = 999 }
Assert-True 'S11 超满分调分被拒绝(400)' ($r.http -eq 400)

# ---------- S12 重新批改清除人工分 ----------
$r = Invoke-Api $teacher 'POST' ("/api/v1/submissions/" + $submissionId + "/regrade") $null
Assert-True 'S12 重新批改 202' ($r.http -eq 202)
Start-Sleep -Seconds 6
$r = Invoke-Api $teacher 'GET' ("/api/v1/submissions/" + $submissionId) $null
Assert-True ('S12b 重批后 GRADED(实际=' + $r.json.data.status + ')') ($r.json.data.status -eq 'GRADED')
$item = @($r.json.data.items | Where-Object { $_.answerId -eq $firstAnswerId })[0]
Assert-True 'S12c 人工分已清除(reviewedScore=null)' ($null -eq $item.reviewedScore)

Write-Host ''
Write-Host ('===== M4 冒烟结果：PASS ' + $script:Pass + ' / FAIL ' + $script:Fail + ' =====')
Write-Host ('motherId=' + $motherId + ' savedQuestionId=' + $savedQuestionId + ' submissionId=' + $submissionId + '（清理用）')
if ($script:Fail -gt 0) { exit 1 } else { exit 0 }
