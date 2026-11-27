# =====================================================================
# _m5s2_full_smoke.ps1 —— AI 知识图解第二步全链路真实冒烟（V2.11 M5）
# 真实模型调用：DeepSeek 生成内容方案 + 豆包 Seedream 5.0 Pro 逐张生成图片
#   S1  admin/teacher/student 登录
#   S2  现场预清理（仅删【测试】图解任务，不动其他数据）
#   S3  教师端 status：豆包图像模型已配置、imageGenerationReady=true
#   S4  班级高频错题接口返回知识点统计
#   S5  创建图解任务（指定豆包图像模型 id=16、DeepSeek 内容模型 id=13）
#   S6  未生成方案就启动图片生成 → 400
#   S7  生成内容方案（真实 DeepSeek）：pages=imageCount、无 DEMO 标记、任务 PLANNED
#   S8  未确认方案就启动图片生成 → 400
#   S9  确认方案：planConfirmedAt 落库、plannedImageCount 锁定
#   S10 未完成生成就下发 → 400
#   S11 启动生成：任务 GENERATING、插入 N 张 PENDING 图片
#   S12 轮询至 COMPLETED（真实豆包逐张生成，最长 9 分钟）
#   S13 教师下载 PDF（代理）→ %PDF 魔数
#   S14 教师下载图片（代理）→ PNG/JPEG 魔数
#   S15 下发 → PUBLISHED
#   S16 学生列表/详情/图片代理/PDF 代理
#   S17 权限负例：学生调教师接口 → 403
#   S18 AI 审计：LLM_KG_PLAN 与 IMAGE_GENERATE 真实落审计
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
        $snip = ''
        if ($script:LastBody) { $snip = $script:LastBody.Substring(0, [Math]::Min(300, $script:LastBody.Length)) }
        Write-Host ("FAIL  " + $name + "  [lastBody=" + $snip + "]") -ForegroundColor Red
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

# 二进制文件下载（curl + Bearer），返回 HTTP 状态码；文件落 $outPath
function Get-Binary($ctx, $path, $outPath) {
    $code = curl.exe -s -o $outPath -w '%{http_code}' -H ('Authorization: Bearer ' + $ctx.token) ($base + $path)
    return [int]$code
}

# ---------- S1 登录 ----------
$admin = Login-Account 'admin' 'Admin@2026'
$teacher = Login-Account 'tg_teacher1' 'TgTest2026'
$student = Login-Account 'tg_student1' 'TgTest2026'
Assert-True 'S1 admin/teacher/student 登录成功' ($null -ne $admin.token -and $null -ne $teacher.token -and $null -ne $student.token)

# ---------- S2 现场预清理（仅【测试】图解任务） ----------
$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$cleanArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e ""DELETE FROM knowledge_graph_image WHERE task_id IN (SELECT id FROM knowledge_graph_task WHERE title LIKE '【测试】%'); DELETE FROM knowledge_graph_task WHERE title LIKE '【测试】%';"""
$null = (cmd /c "`"$mysql`" $cleanArgs 2>nul")

# ---------- S3 教师端模块状态（豆包已配置） ----------
$r = Invoke-Api $teacher 'GET' '/api/v1/teacher/knowledge-graphs/status' $null
Assert-True 'S3 教师可查模块状态' ($r.http -eq 200)
Assert-True ('S3b 图像生成模型已配置（豆包 id=16，实际 imageModelConfigured=' + $r.json.data.imageModelConfigured + '）') ($r.json.data.imageModelConfigured -eq $true)
Assert-True 'S3c imageGenerationReady=true（图片生成流程就绪）' ($r.json.data.imageGenerationReady -eq $true)
$imgOpts = @($r.json.data.imageModelOptions | Where-Object { $_.id -eq 16 })
Assert-True ('S3d 豆包模型出现在教师选项中（' + (@($r.json.data.imageModelOptions).Count) + ' 个 IMAGE 选项）') ($imgOpts.Count -eq 1)
Assert-True 'S3e 教师选项不含密钥字段' ($imgOpts.Count -eq 1 -and $imgOpts[0].PSObject.Properties.Name -notcontains 'apiKey')

# ---------- S4 班级高频错题统计 ----------
$r = Invoke-Api $teacher 'GET' '/api/v1/teacher/knowledge-graphs/hot-knowledge?classId=1&limit=5' $null
Assert-True ('S4 高频错题接口 http=' + $r.http) ($r.http -eq 200)
$hotList = @()
if ($r.http -eq 200) { $hotList = @($r.json.data) }
Write-Host ('      高频错题知识点数：' + $hotList.Count)
$knowledgeIds = @()
foreach ($h in $hotList) { $knowledgeIds += [long]$h.knowledgeId }
if ($knowledgeIds.Count -eq 0) {
    # 兜底：班级 1 无错题数据时，从知识点树取叶子节点
    $r = Invoke-Api $teacher 'GET' '/api/v1/knowledge/tree' $null
    function Find-Leaf($nodes) {
        foreach ($n in $nodes) {
            if (@($n.children).Count -eq 0) { return $n }
            $leaf = Find-Leaf @($n.children)
            if ($leaf) { return $leaf }
        }
        return $null
    }
    $leaf = Find-Leaf @($r.json.data)
    $knowledgeIds = @([long]$leaf.id)
}
Assert-True ('S4b 可选知识点数量=' + $knowledgeIds.Count) ($knowledgeIds.Count -ge 1)

# ---------- S5 创建图解任务（豆包 + DeepSeek） ----------
$r = Invoke-Api $teacher 'POST' '/api/v1/teacher/knowledge-graphs' @{
    classId = 1; title = '【测试】M5第二步全链路图解'; knowledgeIds = $knowledgeIds
    imageModelId = 16; contentModelId = 13
}
Assert-True ('S5 创建图解任务 id=' + $r.json.data) ($r.http -eq 200 -and $null -ne $r.json.data)
$kgId = $r.json.data

# ---------- S6 未生成方案就启动生成 → 400 ----------
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/generate') $null
Assert-True ('S6 无方案不可启动生成 http=' + $r.http) ($r.http -eq 400)

# ---------- S7 生成内容方案（真实 DeepSeek，耗时可达 1-2 分钟） ----------
Write-Host '      正在真实调用 DeepSeek 生成内容方案（可能需要 1-2 分钟）...'
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/plan') @{ modelId = 13; imageCount = 3 }
Assert-True ('S7 方案生成 http=' + $r.http) ($r.http -eq 200)
$planOk = $false
if ($r.http -eq 200) {
    $planOk = ($null -ne $r.json.data.title) -and (@($r.json.data.pages).Count -eq 3) `
        -and ($r.json.data.overview -notmatch '\[DEMO-MODE\]') -and (@($r.json.data.pages) | Where-Object { $_.imagePrompt -eq $null -or $_.imagePrompt.Trim() -eq '' }).Count -eq 0
}
Assert-True ('S7b 方案结构完整（title/overview/pages=3/imagePrompt 全有，无 DEMO 标记）实际 pages=' + @($r.json.data.pages).Count) ($planOk)
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
Assert-True 'S7c 任务状态 PLANNED、planVersion=1、未确认' ($r.json.data.status -eq 'PLANNED' -and $r.json.data.planVersion -eq 1 -and $null -eq $r.json.data.planConfirmedAt)
if ($r.json.data.contentPlan) {
    Assert-True ('S7d 方案标题：' + $r.json.data.contentPlan.Substring(0, [Math]::Min(60, $r.json.data.contentPlan.Length))) ($true)
} else {
    Assert-True 'S7d contentPlan 已落库' ($false)
}

# ---------- S8 未确认方案就启动生成 → 400 ----------
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/generate') $null
Assert-True ('S8 未确认不可启动生成 http=' + $r.http) ($r.http -eq 400)

# ---------- S9 确认方案 ----------
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/plan/confirm') $null
Assert-True ('S9 确认方案 http=' + $r.http) ($r.http -eq 200 -or $r.http -eq 204)
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
Assert-True 'S9b planConfirmedAt 已落库、plannedImageCount=3' ($null -ne $r.json.data.planConfirmedAt -and $r.json.data.plannedImageCount -eq 3)

# ---------- S10 未完成生成就下发 → 400 ----------
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/publish') $null
Assert-True ('S10 未完成生成不可下发 http=' + $r.http) ($r.http -eq 400)

# ---------- S11 启动图片生成（真实豆包逐张） ----------
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/generate') $null
Assert-True ('S11 启动生成 http=' + $r.http) ($r.http -eq 200 -or $r.http -eq 204)
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
Assert-True ('S11b 任务 GENERATING、图片 ' + @($r.json.data.images).Count + ' 张 PENDING/RUNNING') `
    ($r.json.data.status -eq 'GENERATING' -and @($r.json.data.images).Count -eq 3 `
     -and @($r.json.data.images | Where-Object { $_.status -eq 'PENDING' -or $_.status -eq 'RUNNING' }).Count -eq 3)

# ---------- S12 轮询至完成（真实豆包生成，最长 9 分钟） ----------
Write-Host '      正在真实调用豆包 Seedream 5.0 Pro 逐张生成 3 张图片（最长 9 分钟）...'
$deadline = (Get-Date).AddMinutes(9)
$finalStatus = ''
$doneCount = 0
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 15
    $r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
    $finalStatus = [string]$r.json.data.status
    $doneCount = [int]$r.json.data.doneImageCount
    $runInfo = @($r.json.data.images | Where-Object { $_.status -eq 'RUNNING' }).Count
    Write-Host ('      进度：status=' + $finalStatus + ' done=' + $doneCount + '/3 running=' + $runInfo)
    if ($finalStatus -eq 'COMPLETED' -or $finalStatus -eq 'PARTIAL' -or $finalStatus -eq 'FAILED') { break }
}
Assert-True ('S12 生成完成 status=' + $finalStatus + ' done=' + $doneCount + '/3') ($finalStatus -eq 'COMPLETED' -and $doneCount -eq 3)
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
$imgViews = @($r.json.data.images)
Assert-True 'S12b 全部图片 DONE 且 imageUrl 为 fr: 本地落地引用' `
    (@($imgViews | Where-Object { $_.status -eq 'DONE' -and $_.imageUrl -like 'fr:*' }).Count -eq 3)
Assert-True ('S12c PDF 自动合成（pdfUrl=' + $r.json.data.pdfUrl + '）') ($r.json.data.pdfUrl -like 'fr:*')
Assert-True 'S12d 任务无错误信息' ($null -eq $r.json.data.errorMsg -or [string]$r.json.data.errorMsg -eq '')
$firstImageId = $imgViews[0].id

# ---------- S13 教师下载 PDF（代理） ----------
$tmpPdf = Join-Path $env:TEMP ('m5s2-kg-' + $kgId + '.pdf')
$code = Get-Binary $teacher ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/pdf') $tmpPdf
$pdfMagic = $false
if ($code -eq 200 -and (Test-Path $tmpPdf)) {
    $b = [IO.File]::ReadAllBytes($tmpPdf); $pdfMagic = ($b.Length -gt 100 -and $b[0] -eq 0x25 -and $b[1] -eq 0x50 -and $b[2] -eq 0x44 -and $b[3] -eq 0x46)
}
$pdfSize = 0
if (Test-Path $tmpPdf) { $pdfSize = (Get-Item $tmpPdf).Length }
Assert-True ('S13 教师下载 PDF http=' + $code + ' %PDF 魔数通过，大小=' + $pdfSize) ($code -eq 200 -and $pdfMagic)

# ---------- S14 教师下载图片（代理） ----------
$tmpImg = Join-Path $env:TEMP ('m5s2-kg-img-' + $firstImageId + '.png')
$code = Get-Binary $teacher ('/api/v1/teacher/knowledge-graphs/images/' + $firstImageId + '/file') $tmpImg
$imgMagic = $false
if ($code -eq 200 -and (Test-Path $tmpImg)) {
    $b = [IO.File]::ReadAllBytes($tmpImg)
    $png = ($b[0] -eq 0x89 -and $b[1] -eq 0x50 -and $b[2] -eq 0x4E -and $b[3] -eq 0x47)
    $jpg = ($b[0] -eq 0xFF -and $b[1] -eq 0xD8)
    $imgMagic = ($b.Length -gt 1000 -and ($png -or $jpg))
}
Assert-True ('S14 教师下载图片 http=' + $code + ' 魔数通过') ($code -eq 200 -and $imgMagic)

# ---------- S15 下发 ----------
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/publish') $null
Assert-True ('S15 下发 http=' + $r.http) ($r.http -eq 200 -or $r.http -eq 204)
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
Assert-True ('S15b publishStatus=' + $r.json.data.publishStatus) ($r.json.data.publishStatus -eq 'PUBLISHED')

# ---------- S16 学生查看（本班已下发） ----------
$r = Invoke-Api $student 'GET' '/api/v1/student/knowledge-graphs?page=1&size=10' $null
Assert-True 'S16 学生图解列表 http=200' ($r.http -eq 200)
$inList = @($r.json.data.list | Where-Object { $_.id -eq $kgId })
Assert-True ('S16b 列表包含已下发图解（id=' + $kgId + '，共 ' + @($r.json.data.list).Count + ' 条）') ($inList.Count -eq 1)
$r = Invoke-Api $student 'GET' ('/api/v1/student/knowledge-graphs/' + $kgId) $null
Assert-True 'S16c 学生详情 http=200、overview 有值、pdfAvailable=true' `
    ($r.http -eq 200 -and $null -ne $r.json.data.overview -and $r.json.data.pdfAvailable -eq $true)
$stuPages = @($r.json.data.pages)
Assert-True ('S16d 详情 pages=' + $stuPages.Count + '，imageId 全部有值') `
    ($stuPages.Count -eq 3 -and @($stuPages | Where-Object { $null -eq $_.imageId }).Count -eq 0)
$stuImageId = $stuPages[0].imageId
$tmpImg2 = Join-Path $env:TEMP ('m5s2-kg-stuimg-' + $stuImageId + '.png')
$code = Get-Binary $student ('/api/v1/student/knowledge-graphs/images/' + $stuImageId + '/file') $tmpImg2
Assert-True ('S16e 学生图片代理 http=' + $code) ($code -eq 200)
$tmpPdf2 = Join-Path $env:TEMP ('m5s2-kg-stupdf-' + $kgId + '.pdf')
$code = Get-Binary $student ('/api/v1/student/knowledge-graphs/' + $kgId + '/pdf') $tmpPdf2
$stuPdfOk = $false
if ($code -eq 200 -and (Test-Path $tmpPdf2)) {
    $b = [IO.File]::ReadAllBytes($tmpPdf2); $stuPdfOk = ($b[0] -eq 0x25 -and $b[1] -eq 0x50)
}
Assert-True ('S16f 学生 PDF 代理 http=' + $code + ' 魔数通过') ($code -eq 200 -and $stuPdfOk)

# ---------- S17 权限负例 ----------
$r = Invoke-Api $student 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
Assert-True ('S17 学生调教师任务接口被拒绝 http=' + $r.http) ($r.http -eq 403)
$r = Invoke-Api $student 'GET' ('/api/v1/teacher/knowledge-graphs/images/' + $firstImageId + '/file') $null
Assert-True ('S17b 学生调教师图片代理被拒绝 http=' + $r.http) ($r.http -eq 403)
$r = Invoke-Api $teacher 'GET' '/api/v1/student/knowledge-graphs' $null
Assert-True ('S17c 教师调学生接口被拒绝 http=' + $r.http) ($r.http -eq 403)

# ---------- S18 AI 审计落库 ----------
$dbArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e ""SELECT call_type, status, COUNT(*) FROM ai_audit_log WHERE call_type IN ('LLM_KG_PLAN','IMAGE_GENERATE') GROUP BY call_type, status;"""
$out = (cmd /c "`"$mysql`" $dbArgs 2>nul" | Where-Object { $_ -ne $null -and $_ -ne '' })
$planAudit = 0; $imgAudit = 0
foreach ($line in $out) {
    if ($line -match '^LLM_KG_PLAN\s+SUCCESS\s+(\d+)') { $planAudit = [int]$Matches[1] }
    if ($line -match '^IMAGE_GENERATE\s+SUCCESS\s+(\d+)') { $imgAudit = [int]$Matches[1] }
}
Assert-True ('S18 审计：LLM_KG_PLAN SUCCESS=' + $planAudit + '，IMAGE_GENERATE SUCCESS=' + $imgAudit) ($planAudit -ge 1 -and $imgAudit -ge 3)

Write-Host ''
Write-Host ('===== M5 第二步全链路真实冒烟：PASS ' + $script:Pass + ' / FAIL ' + $script:Fail + ' =====')
Write-Host ('真实调用：DeepSeek 内容方案 1 次 + 豆包图片 3 次 + PDF 合成 1 次；测试任务 id=' + $kgId + '（保留供前端联调）')
if ($script:Fail -gt 0) { exit 1 } else { exit 0 }
