﻿# =====================================================================
# _m_mathq_smoke.ps1 —— 数学测试题生成器端到端冒烟（V2.11 测试数据规范化）
# 覆盖：
#   S1  专用测试账号 tg_teacher / tg_student1-3（绑班级 1，已存在视为通过）
#   S2  生成器产出 8 道中文数学题（固定种子，题干含中文、无乱码）
#   S3  教师逐题入库 POST /questions（题库保存）
#   S4  题库查询回读：题干中文正常（无 ? 乱码）、单选选项 4 个且不重复
#   S5  组卷 + 布置 + 发布作业
#   S6  学生1 全部正确作答 → GRADED，客观题满分
#   S7  学生2 简答部分正确（只写第一步）、单选故意错 → 得分居中
#   S8  学生3 简答错误作答、客观题全错 → 得分为低
#   S9  简答题为真实 DeepSeek 批改（GRADE 场景），不使用模拟数据
# 测试数据范围：tg_ 前缀账号、本脚本创建的题目/试卷/作业（题干带【测试】标记）。
# 不触碰其他业务数据，不清库。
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

# 加载数学题生成器（同目录）
. ($PSScriptRoot + '\_mathq_gen.ps1')

# ---------- S1 管理员创建专用测试账号（绑班级 1） ----------
$admin = Login-Account 'admin' 'Admin@2026'
Assert-True 'S1 管理员登录成功' ($null -ne $admin.token)
$created = @()
foreach ($u in @(
    @{ account = 'tg_teacher1';  realName = '数学题生成测试教师'; role = 'TEACHER' },
    @{ account = 'tg_student1';  realName = '数学题测试学生一'; role = 'STUDENT' },
    @{ account = 'tg_student2';  realName = '数学题测试学生二'; role = 'STUDENT' },
    @{ account = 'tg_student3';  realName = '数学题测试学生三'; role = 'STUDENT' }
)) {
    $r = Invoke-Api $admin 'POST' '/api/v1/admin/users' (@{ account = $u.account; realName = $u.realName; role = $u.role; initialPassword = 'TgTest2026'; classIds = @(1) })
    Assert-True ("S1b 创建(或已存在) " + $u.account) ($r.http -eq 200 -or $r.http -eq 201 -or ($r.json -and $r.json.message -match '已存在|exist'))
}

$teacher = Login-Account 'tg_teacher1' 'TgTest2026'
Assert-True 'S1c 教师登录成功' ($null -ne $teacher.token)

# ---------- S2 生成题目（固定种子 20261103，每类 1 道） ----------
$questions = New-MathQuestionSet -Seed 20261103 -CountPerType 1
Assert-True 'S2 生成器产出 8 道题' ($questions.Count -eq 8)
$allChinese = $true; $allNoGarble = $true
foreach ($q in $questions) {
    if ($q.stem -notmatch '[一-龥]') { $allChinese = $false }
    if ($q.stem -match '[?]{3,}' -or $q.stem -match '�') { $allNoGarble = $false }
}
Assert-True 'S2b 题干均为正常中文' $allChinese
Assert-True 'S2c 题干无乱码/问号串' $allNoGarble
$choiceQs = @($questions | Where-Object { $_.questionType -eq 'SINGLE_CHOICE' })
$choiceOk = $true
foreach ($cq in $choiceQs) {
    if (@($cq.options).Count -ne 4) { $choiceOk = $false }
    $contents = @($cq.options | ForEach-Object { $_.content })
    if (($contents | Select-Object -Unique).Count -ne 4) { $choiceOk = $false }
    if (($cq.options | Where-Object { $_.content -eq $null -or $_.content -eq '' }).Count -gt 0) { $choiceOk = $false }
}
Assert-True 'S2d 单选题 4 个选项且不重复' $choiceOk

# ---------- S3 教师逐题入库 ----------
$tag = '【测试】'
$savedIds = @()
foreach ($q in $questions) {
    $payload = @{
        subject = $q.subject; questionType = $q.questionType
        stem = ($tag + $q.stem); options = $q.options; answer = $q.answer
        difficulty = $q.difficulty; knowledgeIds = @(); visibility = 'PRIVATE'
    }
    $r = Invoke-Api $teacher 'POST' '/api/v1/questions' $payload
    $id = $r.json.data.id
    Assert-True ("S3 入库: " + $q.knowledge + " id=" + $id) ($r.http -eq 200 -or $r.http -eq 201) -and ($null -ne $id)
    if ($null -ne $id) { $savedIds += $id; $q.savedId = $id }
}

# ---------- S4 题库回读：中文正常 ----------
$r = Invoke-Api $teacher 'GET' '/api/v1/questions?page=1&size=50' $null
$listItems = @($r.json.data.list | Where-Object { $_.id -in $savedIds })
Assert-True ('S4 回读到 ' + $listItems.Count + ' 道新题') ($listItems.Count -eq $savedIds.Count)
$readOk = $true
foreach ($it in $listItems) {
    if ($it.stem -notmatch '[一-龥]' -or $it.stem -match '[?]{3,}') { $readOk = $false }
}
Assert-True 'S4b 回读题干中文正常、无乱码' $readOk

# ---------- S5 组卷 + 布置 + 发布 ----------
$r = Invoke-Api $teacher 'POST' '/api/v1/papers' @{ name = ($tag + '数学测试卷（自动生成）'); subject = '数学' }
$paperId = $r.json.data.id
Assert-True ('S5 创建试卷 id=' + $paperId) ($null -ne $paperId)
$paperItems = @()
$seq = 1
$scoreMap = @{ SINGLE_CHOICE = 5; TRUE_FALSE = 5; FILL_BLANK = 5; SHORT_ANSWER = 10 }
foreach ($q in $questions) {
    $paperItems += @{ questionId = $q.savedId; seq = $seq; score = $scoreMap[$q.questionType] }
    $seq++
}
$r = Invoke-Api $teacher 'PUT' ("/api/v1/papers/" + $paperId + "/questions") @{ items = $paperItems }
Assert-True 'S5b 试卷装配 8 题' ($r.http -eq 200 -and $r.json.code -eq 0)

$r = Invoke-Api $teacher 'POST' '/api/v1/assignments' @{ classId = 1; paperId = $paperId; title = ($tag + '数学测试作业（自动生成）'); description = '测试数据规范化冒烟作业' }
$assignmentId = $r.json.data.id
Assert-True ('S5c 创建作业 id=' + $assignmentId) ($null -ne $assignmentId)
$r = Invoke-Api $teacher 'POST' ("/api/v1/assignments/" + $assignmentId + "/publish") $null
Assert-True 'S5d 作业发布成功' ($r.http -eq 200 -and $r.json.code -eq 0)

# ---------- 构造三种作答 ----------
function New-StudentAnswers($mode) {
    # mode: right=全部正确; partial=简答部分正确+单选错; wrong=简答错误+客观题全错
    $answers = @()
    foreach ($q in $questions) {
        $type = $q.questionType
        $ans = $null; $ansType = 'TEXT'
        if ($mode -eq 'right') {
            if ($type -eq 'SINGLE_CHOICE') { $ansType = 'OPTION'; $ans = $q.expected }
            elseif ($type -eq 'TRUE_FALSE') { $ansType = 'TEXT'; $ans = $q.expected }
            elseif ($type -eq 'FILL_BLANK') { $ansType = 'TEXT'; $ans = $q.expected }
            else {
                # 简答：写出正确求解过程（基于生成器的解析）
                $ans = $q.analysis
            }
        } elseif ($mode -eq 'partial') {
            if ($type -eq 'SINGLE_CHOICE') { $ansType = 'OPTION'; $ans = 'Z' }
            elseif ($type -eq 'TRUE_FALSE') { $ansType = 'TEXT'; $ans = $q.expected }
            elseif ($type -eq 'FILL_BLANK') { $ansType = 'TEXT'; $ans = $q.expected }
            else {
                # 简答：写出实质性的正确第一步（含结果），但未完成求解（部分正确）
                # 按题目实际参数构造：如「两边同时减去 14，得 4x = 28。后面不会了。」
                if ($q.knowledge -eq '一元一次方程') {
                    # 重新解析该题参数（题干形如 "解方程并写出主要求解过程：9x + 3 = 102。"）
                    if ($q.stem -match '(\d+)x \+ (\d+) = (\d+)') {
                        $a2 = [int]$Matches[1]; $b2 = [int]$Matches[2]; $c2 = [int]$Matches[3]
                        $ax = $c2 - $b2
                        $ans = "两边同时减去 $b2，得 $($a2)x = $ax。后面不会做了。"
                    } else { $ans = '两边移项，但后面不会做了。' }
                } elseif ($q.knowledge -eq '二元一次方程组') {
                    # 题干形如 "解方程组：x + y = 5，x − y = 1。"
                    if ($q.stem -match 'x \+ y = (\d+)，x − y = (\d+)') {
                        $s2 = [int]$Matches[1]; $d2 = [int]$Matches[2]
                        $twoX = $s2 + $d2
                        $ans = "两式相加得 2x = $twoX，但我不会继续求 y。"
                    } else { $ans = '两式相加，但后面不会做了。' }
                } else { $ans = '只写出第一步，后面不会了。' }
            }
        } else {
            if ($type -eq 'SINGLE_CHOICE') { $ansType = 'OPTION'; $ans = 'Z' }
            elseif ($type -eq 'TRUE_FALSE') { $ansType = 'TEXT'; $ans = '错' }
            elseif ($type -eq 'FILL_BLANK') { $ansType = 'TEXT'; $ans = '0' }
            else {
                # 简答：错误解法（移项符号错）
                $ans = '移项得系数为负数，所以方程没有解。'
            }
        }
        $answers += @{ questionId = $q.savedId; answerType = $ansType; studentAnswer = $ans }
    }
    return $answers
}

function Submit-And-Grade($studentAccount, $mode) {
    $stu = Login-Account $studentAccount 'TgTest2026'
    $r = Invoke-Api $stu 'POST' ("/api/v1/assignments/" + $assignmentId + "/submissions") @{}
    $sid = $r.json.data.submissionId
    if ($null -eq $sid) { return $null }
    $answers = New-StudentAnswers $mode
    $r = Invoke-Api $stu 'POST' ("/api/v1/submissions/" + $sid + "/submit") @{ answers = $answers }
    Start-Sleep -Seconds 8    # 等待客观题异步判分（ON_DEMAND 下主观题不自动批改）
    $r = Invoke-Api $stu 'GET' ("/api/v1/submissions/" + $sid) $null
    return @{ sid = $sid; detail = $r.json.data }
}

# ---------- S6 学生1 全部正确 ----------
# M4.5 起新作业默认 ON_DEMAND：提交后仅判断/单选自动判分，填空/简答 PENDING 等教师触发
$res1 = Submit-And-Grade 'tg_student1' 'right'
Assert-True ('S6 提交并批改 submissionId=' + $res1.sid) ($null -ne $res1 -and $null -ne $res1.sid)
Assert-True ('S6b 状态 GRADED(实际=' + $res1.detail.status + ')') ($res1.detail.status -eq 'GRADED')
$objQs = @($questions | Where-Object { $_.questionType -in @('TRUE_FALSE', 'SINGLE_CHOICE') })
$objFull = $true
foreach ($q in $objQs) {
    $it = @($res1.detail.items | Where-Object { $_.questionId -eq $q.savedId })[0]
    if ([double]$it.score -ne [double]$it.maxScore) { $objFull = $false }
}
Assert-True 'S6c 正确卷客观题(判断/单选)全部满分' $objFull
$maxShort = 20.0
$pendingAll = $true
foreach ($it in ($res1.detail.items | Where-Object { $_.questionType -notin @('TRUE_FALSE', 'SINGLE_CHOICE') })) {
    if ($it.gradeStatus -ne 'PENDING') { $pendingAll = $false }
}
Assert-True 'S6d 正确卷主观题(填空/简答)ON_DEMAND 下 PENDING 等教师批改' $pendingAll

# ---------- S7 学生2 部分正确 ----------
$res2 = Submit-And-Grade 'tg_student2' 'partial'
Assert-True ('S7 提交并批改 submissionId=' + $res2.sid) ($null -ne $res2 -and $null -ne $res2.sid)
Assert-True ('S7b 状态 GRADED(实际=' + $res2.detail.status + ')') ($res2.detail.status -eq 'GRADED')
$pendingAll2 = $true
foreach ($it in ($res2.detail.items | Where-Object { $_.questionType -notin @('TRUE_FALSE', 'SINGLE_CHOICE') })) {
    if ($it.gradeStatus -ne 'PENDING') { $pendingAll2 = $false }
}
Assert-True 'S7c 部分正确卷主观题 ON_DEMAND 下 PENDING 等教师批改' $pendingAll2
$objScore2 = 0.0
foreach ($it in ($res2.detail.items | Where-Object { $_.questionType -in @('TRUE_FALSE', 'SINGLE_CHOICE') })) { $objScore2 += [double]$it.score }
Assert-True ('S7d 部分正确卷客观题(判断对、单选错)得分=' + $objScore2 + '（=5）') ($objScore2 -eq 5)

# ---------- S8 学生3 全错 ----------
$res3 = Submit-And-Grade 'tg_student3' 'wrong'
Assert-True ('S8 提交并批改 submissionId=' + $res3.sid) ($null -ne $res3 -and $null -ne $res3.sid)
Assert-True ('S8b 状态 GRADED(实际=' + $res3.detail.status + ')') ($res3.detail.status -eq 'GRADED')
$total3 = [double]$res3.detail.totalScore
Assert-True ('S8c 错误卷总分=' + $total3 + ' ≤ 10（满分 50）') ($total3 -le 10)
$pendingAll3 = $true
foreach ($it in ($res3.detail.items | Where-Object { $_.questionType -notin @('TRUE_FALSE', 'SINGLE_CHOICE') })) {
    if ($it.gradeStatus -ne 'PENDING') { $pendingAll3 = $false }
}
Assert-True 'S8d 错误卷主观题 ON_DEMAND 下 PENDING 等教师批改' $pendingAll3

# ---------- S9 主观题经教师批改任务触发真实 DeepSeek 批改（现有触发方式） ----------
$teacherCtx = Login-Account 'tg_teacher1' 'TgTest2026'
$subjectiveIds = @($questions | Where-Object { $_.questionType -notin @('TRUE_FALSE', 'SINGLE_CHOICE') } | ForEach-Object { $_.savedId })
$r = Invoke-Api $teacherCtx 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @($res1.sid, $res2.sid, $res3.sid); questionIds = $subjectiveIds }
$taskIds = @($r.json.data.taskIds)
Assert-True ('S9 创建3份教师批改任务(5道主观题) count=' + $taskIds.Count) ($r.http -eq 200 -and $taskIds.Count -eq 3)
$views = @()
for ($i = 0; $i -lt 3; $i++) {
    $deadline = (Get-Date).AddSeconds(240)
    $tv = $null
    while ((Get-Date) -lt $deadline) {
        $tr = Invoke-Api $teacherCtx 'GET' ('/api/v1/teacher/grade-tasks/' + $taskIds[$i]) $null
        if ($tr.http -eq 200 -and $tr.json.data.status -in @('COMPLETED', 'PARTIAL', 'FAILED')) { $tv = $tr.json.data; break }
        Start-Sleep -Seconds 3
    }
    Assert-True ('S9' + @('a', 'b', 'c')[$i] + ' 批改任务' + $taskIds[$i] + ' 完成 status=' + $(if ($tv) { $tv.status } else { 'TIMEOUT' })) ($null -ne $tv -and $tv.status -in @('COMPLETED', 'PARTIAL'))
    $views += $tv
}
function Get-ShortScore($taskView) {
    $s = 0.0
    foreach ($it in ($taskView.items | Where-Object { $_.questionType -eq 'SHORT_ANSWER' })) { $s += [double]$it.newScore }
    return $s
}
$shortScore1 = Get-ShortScore $views[0]
$shortScore2 = Get-ShortScore $views[1]
$shortScore3 = Get-ShortScore $views[2]
Assert-True ('S9d 全对卷简答(真实AI)得分=' + $shortScore1 + '/' + $maxShort + ' ≥ 90%') ($shortScore1 -ge $maxShort * 0.9)
Assert-True ('S9e 部分正确简答得分=' + $shortScore2 + '（0 < 得分 < 满分 20）') ($shortScore2 -gt 0 -and $shortScore2 -lt $maxShort)
Assert-True ('S9f 错误卷简答得分=' + $shortScore3 + '（低分，≤ 8）') ($shortScore3 -le 8)
$aiAnalyzed = $true
foreach ($tv in $views) {
    foreach ($it in $tv.items) {
        if ([string]::IsNullOrWhiteSpace([string]$it.analysis)) { $aiAnalyzed = $false }
    }
}
Assert-True 'S9g 主观题(填空/简答)均产生 AI 批改点评（真实 DeepSeek GRADE 场景）' $aiAnalyzed

Write-Host ''
Write-Host ('===== 数学测试题冒烟结果：PASS ' + $script:Pass + ' / FAIL ' + $script:Fail + ' =====')
Write-Host ('题目 ids: ' + ($savedIds -join ','))
Write-Host ('试卷 id=' + $paperId + ' 作业 id=' + $assignmentId)
Write-Host ('测试账号: tg_teacher1 / tg_student1-3（密码 TgTest2026）')
if ($script:Fail -gt 0) { exit 1 } else { exit 0 }
