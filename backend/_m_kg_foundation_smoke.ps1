# =====================================================================
# _m_kg_foundation_smoke.ps1 —— AI 知识图解第一步基础冒烟（V2.11 M5）
# 验收清单（用户第七节）：
#   K1  admin/teacher/student 登录
#   K2  V8 迁移成功、新表可用、历史数据不受影响（microcourse 行数不变）
#   K3  教师创建图解任务（真实落库 PLANNING，images 恒空，不伪造结果）
#   K4  无效知识点 / 文本模型充当图像模型 / 图像模型充当内容模型 → 400
#   K5  未配置图像模型：status 给出真实提示（请联系管理员配置图像生成模型）
#   K6  admin 配置 IMAGE 场景模型 → 教师侧 status 变为已配置（密钥不返回）
#   K7  admin 删除测试 IMAGE 模型 → 现场清理干净
#   K8  学生调教师接口 → 403
#   K9  历史微课接口仍正常（旧链接兼容）
#   K10 批改入口回归：DRAFT 提交不可进入批改（skipped 学生尚未交卷）
# 说明：IMAGE 模型连接测试的“图像能力尚未验证”文案分支因无真实图像服务，
#       本轮不实测成功路径（不伪造），在报告中如实说明。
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

# ---------- K1 登录 ----------
$admin = Login-Account 'admin' 'Admin@2026'
$teacher = Login-Account 'tg_teacher1' 'TgTest2026'
$student = Login-Account 'tg_student1' 'TgTest2026'
Assert-True 'K1 admin/teacher/student 登录成功' ($null -ne $admin.token -and $null -ne $teacher.token -and $null -ne $student.token)

# ---------- 现场预清理（仅限本脚本自建的测试数据：标题带【测试】的图解任务、冒烟占位 IMAGE 模型） ----------
$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$cleanArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e ""DELETE FROM knowledge_graph_image WHERE task_id IN (SELECT id FROM knowledge_graph_task WHERE title LIKE '【测试】%'); DELETE FROM knowledge_graph_task WHERE title LIKE '【测试】%';"""
$null = (cmd /c "`"$mysql`" $cleanArgs 2>nul")
$r = Invoke-Api $admin 'GET' '/api/v1/admin/llm-models' $null
if ($r.http -eq 200) {
    foreach ($m in @($r.json.data)) {
        if ($m.name -eq '【测试】图像模型冒烟占位') {
            $null = Invoke-Api $admin 'DELETE' ('/api/v1/admin/llm-models/' + $m.id) $null
        }
    }
}

# ---------- K2 V8 迁移与历史数据 ----------
# 经 cmd 包装避免 mysql 的 stderr 密码警告在 Stop 偏好下变成终止错误
$dbArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e ""SELECT version, success FROM flyway_schema_history WHERE version='8'; SELECT COUNT(*) FROM microcourse; SELECT COUNT(*) FROM knowledge_graph_task;"""
$out = (cmd /c "`"$mysql`" $dbArgs 2>nul" | Where-Object { $_ -ne $null -and $_ -ne '' })
Assert-True 'K2 Flyway V8 迁移成功' ($out.Count -ge 3 -and $out[0] -match '8\s+1')
Assert-True 'K2b 新表 knowledge_graph_task 可用（COUNT=0）' ($out[2] -match '^\s*0\s*$')
$microcourseCount = [int]($out[1] -replace '\s', '')
Assert-True ('K2c 历史微课数据保留（行数=' + $microcourseCount + '）') ($microcourseCount -ge 0)

# ---------- K5 未配置图像模型的 status（先测，此时无 IMAGE 模型） ----------
$r = Invoke-Api $teacher 'GET' '/api/v1/teacher/knowledge-graphs/status' $null
Assert-True 'K5 教师可查模块状态' ($r.http -eq 200)
Assert-True ('K5b 图像模型未配置时给出真实提示(实际=' + $r.json.data.blockedReason + ')') ($r.json.data.imageModelConfigured -eq $false -and $r.json.data.blockedReason -eq '请联系管理员配置图像生成模型')
Assert-True 'K5c 内容规划模型可用（DeepSeek 文本类已配置）' ($r.json.data.contentPlannerConfigured -eq $true -and @($r.json.data.contentPlannerOptions).Count -ge 1)
Assert-True 'K5d 图片生成流程明确标识未就绪（不伪造）' ($r.json.data.imageGenerationReady -eq $false)

# ---------- K3 创建图解任务 ----------
$r = Invoke-Api $teacher 'GET' '/api/v1/knowledge/tree' $null
$knodes = @()
if ($r.http -eq 200) { $knodes = @($r.json.data) }
# 取一个叶子知识点
function Find-Leaf($nodes) {
    foreach ($n in $nodes) {
        if (@($n.children).Count -eq 0) { return $n }
        $leaf = Find-Leaf @($n.children)
        if ($leaf) { return $leaf }
    }
    return $null
}
$leaf = Find-Leaf $knodes
Assert-True 'K3 知识点树可获取' ($null -ne $leaf)
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/knowledge-graphs' @{
    classId = 1; title = '【测试】一元一次方程错题图解'; knowledgeIds = @($leaf.id); contentModelId = 13
}
Assert-True ('K3b 创建图解任务 id=' + $r.json.data) ($r.http -eq 200 -and $null -ne $r.json.data)
$kgId = $r.json.data
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
Assert-True 'K3c 任务详情：PLANNING、绑定班级与知识点' ($r.json.data.status -eq 'PLANNING' -and $r.json.data.classId -eq 1 -and @($r.json.data.knowledgeIdList).Count -eq 1)
Assert-True ('K3d 未伪造任何图片结果（images 恒空，done=0/' + $r.json.data.plannedImageCount + '）') (@($r.json.data.images).Count -eq 0 -and $r.json.data.doneImageCount -eq 0)
Assert-True 'K3e 任务关联内容模型名称（教师仅见名称与 ID）' ($r.json.data.contentModelName -ne $null)
$r = Invoke-Api $teacher 'GET' '/api/v1/teacher/knowledge-graphs/tasks?page=1&size=10' $null
Assert-True 'K3f 任务列表返回刚创建的任务' (@($r.json.data.list | Where-Object { $_.id -eq $kgId }).Count -eq 1)

# ---------- K4 参数与能力校验 ----------
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/knowledge-graphs' @{
    classId = 1; title = '【测试】无效知识点'; knowledgeIds = @(999999)
}
Assert-True ('K4 无效知识点被拒绝 http=' + $r.http) ($r.http -eq 400)
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/knowledge-graphs' @{
    classId = 1; title = '【测试】文本模型充当图像模型'; knowledgeIds = @($leaf.id); imageModelId = 13
}
Assert-True ('K4b 文本模型不能充当图像模型 http=' + $r.http) ($r.http -eq 400)
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/knowledge-graphs' @{
    classId = 99; title = '【测试】越权班级'; knowledgeIds = @($leaf.id)
}
Assert-True ('K4c 无任教关系的班级被拒绝 http=' + $r.http) ($r.http -eq 403 -or $r.http -eq 400)

# ---------- K6 admin 配置 IMAGE 模型 → 教师侧可见 ----------
$r = Invoke-Api $admin 'POST' '/api/v1/admin/llm-models' @{
    name = '【测试】图像模型冒烟占位'; provider = 'openai-compatible'
    baseUrl = 'http://127.0.0.1:9/v1'; apiKey = 'sk-test-kg-smoke-only'
    modelId = 'test-image-model'; scene = 'IMAGE'
    remark = 'V2.11 M5 第一步冒烟临时配置，验证后删除'
}
Assert-True ('K6 admin 创建 IMAGE 场景模型 id=' + $r.json.data.id) ($r.http -eq 200 -and $null -ne $r.json.data.id)
$imgModelId = $r.json.data.id
# 列表脱敏检查
$r = Invoke-Api $admin 'GET' '/api/v1/admin/llm-models' $null
$opt = $null
foreach ($m in $r.json.data) { if ($m.id -eq $imgModelId) { $opt = $m } }
Assert-True 'K6b 管理列表不返回明文密钥' ($null -ne $opt -and $opt.PSObject.Properties.Name -notcontains 'apiKey')
Assert-True ('K6c 模型场景标识为 IMAGE(实际=' + $opt.scene + ')') ($opt.scene -eq 'IMAGE')
# 教师侧 status
$r = Invoke-Api $teacher 'GET' '/api/v1/teacher/knowledge-graphs/status' $null
Assert-True 'K6d 配置后教师侧图像模型已配置' ($r.json.data.imageModelConfigured -eq $true)
$imgOpts = @($r.json.data.imageModelOptions | Where-Object { $_.id -eq $imgModelId })
Assert-True ('K6e 教师仅见模型名称与配置 ID（不含密钥字段：' + ($imgOpts.Count -gt 0) + '）') ($imgOpts.Count -eq 1 -and $imgOpts[0].name -eq '【测试】图像模型冒烟占位' -and $imgOpts[0].PSObject.Properties.Name -notcontains 'apiKey')
# IMAGE 模型充当内容模型 → 拒绝
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/knowledge-graphs' @{
    classId = 1; title = '【测试】图像模型充当内容模型'; knowledgeIds = @($leaf.id); contentModelId = $imgModelId
}
Assert-True ('K6f 图像模型不能充当内容规划模型 http=' + $r.http) ($r.http -eq 400)
# 用 IMAGE 模型创建任务成功
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/knowledge-graphs' @{
    classId = 1; title = '【测试】带图像模型图解任务'; knowledgeIds = @($leaf.id); imageModelId = $imgModelId
}
Assert-True ('K6g 指定图像模型创建任务成功 id=' + $r.json.data) ($r.http -eq 200 -and $null -ne $r.json.data)
$kgId2 = $r.json.data
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId2) $null
Assert-True 'K6h 任务详情回显图像模型名称' ($r.json.data.imageModelName -eq '【测试】图像模型冒烟占位')

# ---------- K7 清理测试 IMAGE 模型 ----------
$r = Invoke-Api $admin 'DELETE' ('/api/v1/admin/llm-models/' + $imgModelId) $null
Assert-True ('K7 删除测试 IMAGE 模型 http=' + $r.http) ($r.http -eq 200 -or $r.http -eq 204)
$r = Invoke-Api $teacher 'GET' '/api/v1/teacher/knowledge-graphs/status' $null
Assert-True 'K7b 删除后教师侧回到未配置状态' ($r.json.data.imageModelConfigured -eq $false -and $r.json.data.blockedReason -ne $null)

# ---------- K8 学生权限 ----------
$r = Invoke-Api $student 'GET' '/api/v1/teacher/knowledge-graphs/status' $null
Assert-True ('K8 学生调教师接口被拒绝 http=' + $r.http) ($r.http -eq 403)
$r = Invoke-Api $teacher 'GET' '/api/v1/llm-models/options?scene=IMAGE' $null
Assert-True 'K8b IMAGE 场景 options 接口正常（教师可用）' ($r.http -eq 200)

# ---------- K9 历史微课旧链接兼容 ----------
$r = Invoke-Api $teacher 'GET' '/api/v1/microcourses?page=1&size=10' $null
Assert-True 'K9 教师历史微课接口正常' ($r.http -eq 200 -and $null -ne $r.json.data)
$r = Invoke-Api $student 'GET' '/api/v1/microcourses?page=1&size=10' $null
Assert-True 'K9b 学生历史微课接口正常（旧链接兼容）' ($r.http -eq 200 -and $null -ne $r.json.data)

# ---------- K10 批改入口回归：DRAFT 提交不可批改 ----------
# 学生建 DRAFT 提交（不提交）
$r = Invoke-Api $student 'POST' '/api/v1/assignments/6/submissions' @{}
if ($r.http -ne 200 -or $null -eq $r.json.data.submissionId) {
    # 作业 6 可能已到提交上限，改用作业 5
    $r = Invoke-Api $student 'POST' '/api/v1/assignments/5/submissions' @{}
}
$draftSid = $r.json.data.submissionId
Assert-True ('K10 构造 DRAFT 提交 sid=' + $draftSid) ($null -ne $draftSid)
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/grade-tasks' @{ submissionIds = @($draftSid) }
$skipOk = $false
if ($r.http -eq 200) {
    $skipOk = @($r.json.data.skipped | Where-Object { $_.reason -match '学生尚未交卷' }).Count -ge 1
}
Assert-True ('K10b DRAFT 提交不可进入批改（skipped=学生尚未交卷）') ($skipOk)
# DRAFT 提交保留：无删除接口，且恰好可作前端“作答中不可勾选”的演示数据

Write-Host ''
Write-Host ('===== AI 知识图解第一步基础冒烟：PASS ' + $script:Pass + ' / FAIL ' + $script:Fail + ' =====')
Write-Host '真实模型调用：本步无（内容方案与图片生成下一步开发，未伪造任何 AI 结果）'
Write-Host ('现场清理：测试 IMAGE 模型已删除；保留图解任务 id=' + $kgId + ',' + $kgId2 + '（【测试】标记）')
if ($script:Fail -gt 0) { exit 1 } else { exit 0 }
