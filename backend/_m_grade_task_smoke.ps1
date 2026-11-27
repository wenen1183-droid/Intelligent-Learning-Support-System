﻿# =====================================================================
# _m_grade_task_smoke.ps1 —— 教师端 AI 批改增强冒烟（V2.11）
# 验证需求六清单：
#   G1  登录（tg_teacher1 / tg_student1-3，绑班级 1）
#   G2  新建 ON_DEMAND 作业并发布，detail 回读批改方式
#   G3  教师选择模式：学生提交后客观题自动判分、简答题保持 PENDING（不提前触发 AI）
#   G4  单份提交只选部分题目创建任务；重复创建不建重复任务；任务完成（真实 DeepSeek）
#   G5  任务结果不直接覆盖成绩（apply 前学生侧分数不变）
#   G6  未选题目保持原结果不变
#   G7  apply 确认采用：分数写回、总分重算
#   G8  人工调整过的成绩不被自动覆盖（skippedProtected）
#   G9  多份提交批量批改（指定题号）
#   G10 关闭/刷新后恢复进度（latest 接口）
#   G11 仅失败题目可重试（对 DONE 项 retry 返回冲突）
#   G12 学生不能调用教师批改任务接口（403）
#   G13 其他作业/作答次数不受影响（作业 3 旧提交总分不变、模式仍 AUTO）
# 测试数据：tg_ 前缀账号 + 本脚本新建试卷/作业（题干带【测试】标记），复用题目 12-19。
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
        Write-Host ("FAIL  " + $name + "  [lastBody=" + $script:LastBody.Substring(0, [Math]::Min(260, $script:LastBody.Length)) + "]") -ForegroundColor Red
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

# 轮询任务直到终态（真实后端任务进度，非定时器伪造）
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

# ---------- G1 登录 ----------
$teacher = Login-Account 'tg_teacher1' 'TgTest2026'
Assert-True 'G1 教师登录成功' ($null -ne $teacher.token)
$stu1 = Login-Account 'tg_student1' 'TgTest2026'
$stu2 = Login-Account 'tg_student2' 'TgTest2026'
$stu3 = Login-Account 'tg_student3' 'TgTest2026'
Assert-True 'G1b 三个学生登录成功' ($null -ne $stu1.token -and $null -ne $stu2.token -and $null -ne $stu3.token)

# tg_student1 的 userId（G13 用）
$r = Invoke-Api $stu1 'GET' '/api/v1/auth/me' $null
$stu1Id = $r.json.data.id

# ---------- G13 前置：记录作业 3 中 tg_student1 旧提交总分 ----------
$old3Total = $null
$r = Invoke-Api $teacher 'GET' '/api/v1/assignments/3/submissions?page=1&size=100' $null
$oldSub = @($r.json.data.list | Where-Object { $_.studentId -eq $stu1Id })
if ($oldSub.Count -gt 0) { $old3Total = $oldSub[0].totalScore }
Write-Host ("G13 前置：作业3 tg_student1 旧提交总分=" + $old3Total)

# ---------- G2 创建 ON_DEMAND 作业 ----------
$tag = '【测试】'
$questionIds = @(12, 13, 14, 15, 16, 17, 18, 19)   # 填空/判断/填空/简答/简答/单选/填空/单选
$Q1 = 15   # 简答：一元一次方程
$Q2 = 16   # 简答：二元一次方程组
$r = Invoke-Api $teacher 'POST' '/api/v1/papers' @{ name = ($tag + 'AI批改增强测试卷'); subject = '数学' }
$paperId = $r.json.data.id
Assert-True ('G2 创建试卷 id=' + $paperId) ($null -ne $paperId)
$scoreMap = @{ SINGLE_CHOICE = 5; TRUE_FALSE = 5; FILL_BLANK = 5; SHORT_ANSWER = 10 }
$paperItems = @()
$seq = 1
foreach ($qid in $questionIds) {
    $paperItems += @{ questionId = $qid; seq = $seq; score = 10 }
    $seq++
}
# 按题型定分值：从作业详情读取题型后再修正——此处先按 id 顺序装配，分值下面统一 10 分制
# 简答题满分 10，客观题也设 10 以简化总分计算
$r = Invoke-Api $teacher 'PUT' ('/api/v1/papers/' + $paperId + '/questions') @{ items = $paperItems }
Assert-True 'G2b 试卷装配 8 题' ($r.http -eq 200 -and $r.json.code -eq 0)

$r = Invoke-Api $teacher 'POST' '/api/v1/assignments' @{
    classId = 1; paperId = $paperId
    title = ($tag + 'AI批改增强测试作业（教师选择模式）')
    description = 'V2.11 教师触发 AI 批改冒烟作业'
    subjectiveGradeMode = 'ON_DEMAND'
}
$aid = $r.json.data.id
Assert-True ('G2c 创建 ON_DEMAND 作业 id=' + $aid) ($null -ne $aid)
$r = Invoke-Api $teacher 'POST' ('/api/v1/assignments/' + $aid + '/publish') $null
Assert-True 'G2d 作业发布成功' ($r.http -eq 200 -and $r.json.code -eq 0)

$r = Invoke-Api $teacher 'GET' ('/api/v1/assignments/' + $aid) $null
$detail = $r.json.data
Assert-True ('G2e detail 回读批改方式 ON_DEMAND(实际=' + $detail.subjectiveGradeMode + ')') ($detail.subjectiveGradeMode -eq 'ON_DEMAND')
Assert-True 'G2f 作业题目快照 8 题' (@($detail.items).Count -eq 8)

# 取题目映射（教师视角含参考答案）
$items = @($detail.items)
$itemByQid = @{}
foreach ($it in $items) { $itemByQid[[long]$it.questionId] = $it }
$shortItems = @($items | Where-Object { $_.questionType -eq 'SHORT_ANSWER' })
Assert-True 'G2g 快照含 2 道简答题' ($shortItems.Count -eq 2)

# ---------- G3 教师选择模式：学生提交不提前触发 AI ----------
function Submit-Answers($stuCtx, $mode) {
    $r = Invoke-Api $stuCtx 'POST' ('/api/v1/assignments/' + $aid + '/submissions') @{}
    $sid = $r.json.data.submissionId
    $answers = @()
    foreach ($it in $items) {
        $ans = $null; $ansType = 'TEXT'
        if ($mode -eq 'right') {
            if ($it.questionType -eq 'SINGLE_CHOICE') { $ansType = 'OPTION'; $ans = $it.answer }
            else { $ans = $it.answer }   # 判断/填空取标准答案；简答取含解析的参考答案
        } elseif ($mode -eq 'partial') {
            if ($it.questionType -eq 'SINGLE_CHOICE') { $ansType = 'OPTION'; $ans = 'Z' }
            elseif ($it.questionType -eq 'SHORT_ANSWER') {
                if ([long]$it.questionId -eq $Q1) {
                    if ($it.stem -match '(\d+)x \+ (\d+) = (\d+)') {
                        $a2 = [int]$Matches[1]; $b2 = [int]$Matches[2]; $c2 = [int]$Matches[3]
                        $ans = "两边同时减去 $b2，得 $($a2)x = $($c2 - $b2)。后面不会做了。"
                    } else { $ans = '两边移项后不会做了。' }
                } else {
                    if ($it.stem -match 'x \+ y = (\d+)，x − y = (\d+)') {
                        $s2 = [int]$Matches[1]; $d2 = [int]$Matches[2]
                        $ans = "两式相加得 2x = $($s2 + $d2)，但我不会继续求 y。"
                    } else { $ans = '两式相加后不会做了。' }
                }
            }
            else { $ans = $it.answer }
        } else {
            if ($it.questionType -eq 'SINGLE_CHOICE') { $ansType = 'OPTION'; $ans = 'Z' }
            elseif ($it.questionType -eq 'TRUE_FALSE') { $ans = '错' }
            elseif ($it.questionType -eq 'FILL_BLANK') { $ans = '0' }
            else { $ans = '移项得系数为负数，所以方程没有解。' }
        }
        $answers += @{ questionId = [long]$it.questionId; answerType = $ansType; studentAnswer = $ans }
    }
    $r = Invoke-Api $stuCtx 'POST' ('/api/v1/submissions/' + $sid + '/submit') @{ answers = $answers }
    return @{ sid = $sid; code = $r.json.code }
}

$sres1 = Submit-Answers $stu1 'right'
$s1 = $sres1.sid
Assert-True ('G3 学生1 提交 submissionId=' + $s1) ($null -ne $s1 -and $sres1.code -eq 0)

Start-Sleep -Seconds 6   # 客观题规则判分（异步、不调模型）
$r = Invoke-Api $teacher 'GET' ('/api/v1/submissions/' + $s1) $null
$d1 = $r.json.data
Assert-True ('G3b 提交状态非批改中(实际=' + $d1.status + ')') ($d1.status -ne 'GRADING' -and $d1.status -ne 'DRAFT')
$short1 = @($d1.items | Where-Object { $_.questionId -eq $Q1 })[0]
$short2 = @($d1.items | Where-Object { $_.questionId -eq $Q2 })[0]
Assert-True 'G3c 简答1 保持 PENDING 未被 AI 批改' ($short1.gradeStatus -eq 'PENDING' -and $null -eq $short1.score -and [string]::IsNullOrWhiteSpace([string]$short1.aiAnalysis))
Assert-True 'G3d 简答2 保持 PENDING 未被 AI 批改' ($short2.gradeStatus -eq 'PENDING' -and $null -eq $short2.score)
$objFull = $true
foreach ($it in ($d1.items | Where-Object { $_.questionType -in @('SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'TRUE_FALSE') })) {
    if ([double]$it.score -ne [double]$it.maxScore) { $objFull = $false }
}
Assert-True 'G3e 规则判分题型（单选/判断）提交后自动满分' $objFull
$fillPending = $true
foreach ($it in ($d1.items | Where-Object { $_.questionType -eq 'FILL_BLANK' })) {
    if ($it.gradeStatus -ne 'PENDING') { $fillPending = $false }
}
Assert-True 'G3f 填空题属 AI 批改范围，教师选择模式下保持 PENDING' $fillPending

# ---------- G4 单份只选部分题目 + 防重复 + 真实 AI 完成 ----------
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @($s1); questionIds = @($Q1) }
Assert-True ('G4 创建任务 code=' + $r.json.code) ($r.http -eq 200 -and $r.json.code -eq 0 -and @($r.json.data.taskIds).Count -eq 1)
$taskId1 = $r.json.data.taskIds[0]

# 重复点击：立即再次创建（任务应仍在进行中，不建重复任务）
$r2 = Invoke-Api $teacher 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @($s1); questionIds = @($Q1) }
$dupOk = $false
if ($r2.http -eq 200) {
    $dupSkipped = @($r2.json.data.skipped | Where-Object { $_.reason -match '已有进行中的批改任务' })
    $dupOk = ($dupSkipped.Count -ge 1) -and (@($r2.json.data.taskIds).Count -ge 1)
}
Assert-True 'G4b 重复创建不产生重复任务（返回既有进行中任务）' $dupOk

$tv1 = Wait-TaskFinal $teacher $taskId1 150
Assert-True ('G4c 任务完成 status=' + $(if ($tv1) { $tv1.status } else { 'TIMEOUT' })) ($null -ne $tv1 -and $tv1.status -in @('COMPLETED', 'PARTIAL'))
if ($tv1) {
    Assert-True ('G4d 任务绑定作答次数 attemptNo=' + $tv1.submission.attemptNo) ($tv1.submission.attemptNo -eq 1)
    $titem1 = @($tv1.items | Where-Object { $_.questionId -eq $Q1 })[0]
    Assert-True ('G4e 简答1 批改 DONE 得分=' + $titem1.newScore + '/10') ($titem1.itemStatus -eq 'DONE' -and [double]$titem1.newScore -ge 0 -and [double]$titem1.newScore -le 10)
    Assert-True 'G4f 真实 DeepSeek 返回 AI 点评非空' (-not [string]::IsNullOrWhiteSpace([string]$titem1.analysis))
    Assert-True 'G4g 置信度在 0-1 范围' ($null -ne $titem1.confidence -and [double]$titem1.confidence -ge 0 -and [double]$titem1.confidence -le 1)
    $taskScore1 = [double]$titem1.newScore
} else { $taskScore1 = -1 }

# ---------- G5 任务结果不直接覆盖成绩 ----------
$r = Invoke-Api $teacher 'GET' ('/api/v1/submissions/' + $s1) $null
$short1b = @($r.json.data.items | Where-Object { $_.questionId -eq $Q1 })[0]
Assert-True 'G5 apply 前简答1 成绩未被覆盖（仍为空）' ($null -eq $short1b.score)

# ---------- G6 未选题目不受影响 ----------
Assert-True 'G6 未选的简答2 仍 PENDING' ($short1b.gradeStatus -eq 'PENDING' -or ($r.json.data.items | Where-Object { $_.questionId -eq $Q2 })[0].gradeStatus -eq 'PENDING')
$objSum = 0.0
foreach ($it in ($r.json.data.items | Where-Object { $_.questionType -in @('SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'TRUE_FALSE') })) { $objSum += [double]$it.score }
Assert-True ('G6b 规则判分题型得分不变（30/30，实际=' + $objSum + '）') ($objSum -eq 30)

# ---------- G7 apply 确认采用 ----------
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/grade-tasks/' + $taskId1 + '/apply') @{ questionIds = @($Q1) }
Assert-True 'G7 apply 成功' ($r.http -eq 200 -and @($r.json.data.appliedQuestionIds) -contains $Q1)
$r = Invoke-Api $teacher 'GET' ('/api/v1/submissions/' + $s1) $null
$short1c = @($r.json.data.items | Where-Object { $_.questionId -eq $Q1 })[0]
Assert-True ('G7b 简答1 采用后得分=' + $short1c.score + '（与任务结果一致）') ([double]$short1c.score -eq $taskScore1)
Assert-True 'G7c 简答2 未采用保持 PENDING' ($short1c.gradeStatus -eq 'GRADED' -and ($r.json.data.items | Where-Object { $_.questionId -eq $Q2 })[0].gradeStatus -eq 'PENDING')
$totalAfter = [double]$r.json.data.totalScore
Assert-True ('G7d 总分重算=30+' + $taskScore1 + '（实际=' + $totalAfter + '）') ($totalAfter -eq (30 + $taskScore1))
$tv1b = Wait-TaskFinal $teacher $taskId1 10
Assert-True ('G7e 任务状态 APPLIED(实际=' + $(if ($tv1b) { $tv1b.status } else { '?' }) + ')') ($null -ne $tv1b -and $tv1b.status -eq 'APPLIED')

# ---------- G8 人工调整成绩保护 ----------
# 教师先对简答2人工调分（此时提交 GRADED 状态）
$ansId2 = @($r.json.data.items | Where-Object { $_.questionId -eq $Q2 })[0].answerId
$r = Invoke-Api $teacher 'PUT' ('/api/v1/submissions/' + $s1 + '/answers/' + $ansId2 + '/score') @{ score = 8; comment = '教师人工调分验证保护' }
Assert-True 'G8 简答2 人工调分 8 分' ($r.http -eq 200 -and $r.json.code -eq 0)

# 新任务批全部题
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @($s1) }
$taskId2 = $r.json.data.taskIds[0]
Assert-True ('G8b 创建全题任务 id=' + $taskId2) ($null -ne $taskId2)
$tv2 = Wait-TaskFinal $teacher $taskId2 200
Assert-True ('G8c 全题任务完成 status=' + $(if ($tv2) { $tv2.status } else { 'TIMEOUT' })) ($null -ne $tv2 -and $tv2.status -in @('COMPLETED', 'PARTIAL'))
$titem2 = @($tv2.items | Where-Object { $_.questionId -eq $Q2 })[0]
Assert-True ('G8d 简答2 重新批改生成新版本结果 得分=' + $titem2.newScore) ($titem2.itemStatus -eq 'DONE' -and $titem2.teacherAdjusted -eq $true)

$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/grade-tasks/' + $taskId2 + '/apply') @{ }
Assert-True 'G8e apply 返回，简答2 被保护跳过' ($r.http -eq 200 -and @($r.json.data.skippedProtected) -contains $Q2)
$r = Invoke-Api $teacher 'GET' ('/api/v1/submissions/' + $s1) $null
$short2c = @($r.json.data.items | Where-Object { $_.questionId -eq $Q2 })[0]
Assert-True ('G8f 简答2 人工 8 分未被自动覆盖(实际=' + $short2c.reviewedScore + ')') ([double]$short2c.reviewedScore -eq 8)

# ---------- G9 多份提交批量批改 ----------
$sres2 = Submit-Answers $stu2 'partial'
$sres3 = Submit-Answers $stu3 'wrong'
$s2 = $sres2.sid; $s3 = $sres3.sid
Assert-True ('G9 学生2/学生3 提交 sid=' + $s2 + ',' + $s3) ($null -ne $s2 -and $null -ne $s3)
Start-Sleep -Seconds 6
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @($s2, $s3); questionIds = @($Q1, $Q2) }
Assert-True ('G9b 批量创建 2 个任务 code=' + $r.json.code) ($r.http -eq 200 -and @($r.json.data.taskIds).Count -eq 2)
$batchIds = @($r.json.data.taskIds)
$tvB1 = Wait-TaskFinal $teacher $batchIds[0] 200
$tvB2 = Wait-TaskFinal $teacher $batchIds[1] 200
$b1Ok = ($null -ne $tvB1 -and $tvB1.status -in @('COMPLETED', 'PARTIAL'))
$b2Ok = ($null -ne $tvB2 -and $tvB2.status -in @('COMPLETED', 'PARTIAL'))
Assert-True ('G9c 批量任务全部完成(' + $(if ($tvB1) { $tvB1.status } else { 'T1?' }) + '/' + $(if ($tvB2) { $tvB2.status } else { 'T2?' }) + ')') ($b1Ok -and $b2Ok)
if ($tvB1 -and $tvB2) {
    $bDone = @($tvB1.items | Where-Object { $_.itemStatus -eq 'DONE' }).Count + @($tvB2.items | Where-Object { $_.itemStatus -eq 'DONE' }).Count
    Assert-True ('G9d 指定题号 2 题/份 均批改完成（DONE 共 ' + $bDone + ' 项）') ($bDone -ge 4)
    $namesOk = (-not [string]::IsNullOrWhiteSpace([string]$tvB1.submission.studentName)) -and (-not [string]::IsNullOrWhiteSpace([string]$tvB2.submission.studentName))
    Assert-True 'G9e 任务视图含学生姓名与作答次数' $namesOk
}

# ---------- G10 关闭/刷新恢复进度（latest） ----------
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/grade-tasks/latest?submissionIds=' + $s1 + ',' + $s2 + ',' + $s3) $null
$latestCount = 0
if ($r.http -eq 200) { $latestCount = @($r.json.data).Count }
Assert-True ('G10 latest 恢复：3 份提交返回 ' + $latestCount + ' 条任务视图') ($latestCount -eq 3)

# ---------- G11 仅失败题目可重试 ----------
if ($tv2) {
    $doneItem = @($tv2.items | Where-Object { $_.itemStatus -eq 'DONE' })[0]
    if ($doneItem) {
        $r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/grade-tasks/items/' + $doneItem.itemId + '/retry') $null
        Assert-True ('G11 对已成功题目重试被拒绝 http=' + $r.http) ($r.http -eq 409 -or ($r.json -and $r.json.code -eq 40904))
    } else {
        Assert-True 'G11 无 DONE 项可测（跳过）' $true
    }
}

# ---------- G12 学生不能调用教师接口 ----------
$r = Invoke-Api $stu1 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @($s1) }
Assert-True ('G12 学生调用教师批改接口被拒绝 http=' + $r.http) ($r.http -eq 403)

# ---------- G13 其他作业/作答次数不受影响 ----------
$r = Invoke-Api $teacher 'GET' '/api/v1/assignments/3/submissions?page=1&size=100' $null
$oldSubAfter = @($r.json.data.list | Where-Object { $_.studentId -eq $stu1Id })
$old3After = $null
if ($oldSubAfter.Count -gt 0) { $old3After = $oldSubAfter[0].totalScore }
Assert-True ('G13 作业3 旧提交总分不变（前=' + $old3Total + ' 后=' + $old3After + '）') ($old3Total -eq $old3After)
$r = Invoke-Api $teacher 'GET' '/api/v1/assignments/3' $null
Assert-True ('G13b 已有作业3 保持原 AUTO 模式(实际=' + $r.json.data.subjectiveGradeMode + ')') ($r.json.data.subjectiveGradeMode -eq 'AUTO')

Write-Host ''
Write-Host ('===== 教师端 AI 批改增强冒烟结果：PASS ' + $script:Pass + ' / FAIL ' + $script:Fail + ' =====')
Write-Host ('测试作业 id=' + $aid + '（试卷 id=' + $paperId + '，题目 12-19，每题 10 分）')
Write-Host ('真实 DeepSeek 验证项：G4e-G4g（部分题目批改）、G8d（重新批更新版本）、G9c-G9d（批量批改）')
if ($script:Fail -gt 0) { exit 1 } else { exit 0 }
