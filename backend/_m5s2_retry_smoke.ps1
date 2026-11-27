# =====================================================================
# _m5s2_retry_smoke.ps1 —— M5 第二步收尾冒烟：豆包恢复后重试图片→PDF→下发→学生查看
# 任务 id=7 现场保留（PARTIAL，3 张图 FAILED），不重复消耗已验证通过的 S1-S11 环节
#   R1  teacher/student 登录
#   R2  任务 id=7 现状：PARTIAL、3 张 FAILED
#   R3  逐张重试 ×3（真实豆包生成）
#   R4  轮询至 COMPLETED（最长 8 分钟）
#   R5  教师下载 PDF → %PDF 魔数；下载图片 → PNG/JPEG 魔数
#   R6  下发 → PUBLISHED
#   R7  学生列表/详情/图片/PDF + 权限负例
#   R8  审计：IMAGE_GENERATE SUCCESS ≥ 3
# =====================================================================
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'
$script:Pass = 0
$script:Fail = 0
$script:LastBody = ''
$kgId = 10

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

function Login-Account($account, $password) {
    $sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $body = [Text.Encoding]::UTF8.GetBytes(('{"account":"' + $account + '","password":"' + $password + '"}'))
    $resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body $body `
        -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
    $token = ((Read-BodyUtf8 $resp) | ConvertFrom-Json).data.token
    $null = Invoke-WebRequest -Uri ($base + '/api/v1/auth/me') -Method GET `
        -Headers @{ Authorization = "Bearer $token" } -WebSession $sess -UseBasicParsing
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
            $sr = New-Object IO.StreamReader($_.Exception.Response.GetResponseStream(), [Text.Encoding]::UTF8)
            $txt = $sr.ReadToEnd()
        } else { throw }
        $script:LastBody = $txt
        $j = $null
        try { $j = ($txt | ConvertFrom-Json) } catch {}
        return @{ http = $code; json = $j }
    }
}

function Get-Binary($ctx, $path, $outPath) {
    $code = curl.exe -s -o $outPath -w '%{http_code}' -H ('Authorization: Bearer ' + $ctx.token) ($base + $path)
    return [int]$code
}

# ---------- R1 登录 ----------
$teacher = Login-Account 'tg_teacher1' 'TgTest2026'
$student = Login-Account 'tg_student1' 'TgTest2026'
Assert-True 'R1 teacher/student 登录成功' ($null -ne $teacher.token -and $null -ne $student.token)

# ---------- R2 任务现状 ----------
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
$imgs = @($r.json.data.images)
$failedImgs = @($imgs | Where-Object { $_.status -eq 'FAILED' })
Assert-True ('R2 任务 id=7 现状 ' + $r.json.data.status + '，FAILED 图片 ' + $failedImgs.Count + ' 张') `
    ($r.http -eq 200 -and ($r.json.data.status -eq 'PARTIAL' -or $r.json.data.status -eq 'FAILED') -and $failedImgs.Count -ge 1 -and $failedImgs.Count -le 3)
if ($failedImgs.Count -lt 1 -or $failedImgs.Count -gt 3) {
    Write-Host ('===== 现场与预期不符，终止（避免误操作真实任务）===== PASS ' + $script:Pass + ' / FAIL ' + $script:Fail)
    exit 1
}

# ---------- R3 重试第一张失败图片 ----------
# retryImage 触发 Runner 后会自动重跑任务内全部 FAILED 图片（继续生成语义），
# 因此只需重试一张；任务 GENERATING 期间后续重试会被后端正确拒绝（409）
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/images/' + $failedImgs[0].id + '/retry') $null
Assert-True ('R3 重试图片 seq=' + $failedImgs[0].seq + ' http=' + $r.http) ($r.http -eq 200 -or $r.http -eq 204)

# ---------- R4 轮询至 COMPLETED ----------
Write-Host '      正在真实调用豆包逐张重新生成 3 张图片（最长 8 分钟）...'
$deadline = (Get-Date).AddMinutes(8)
$finalStatus = ''
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 15
    $r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
    $finalStatus = [string]$r.json.data.status
    Write-Host ('      进度：status=' + $finalStatus + ' done=' + $r.json.data.doneImageCount + '/3')
    if ($finalStatus -eq 'COMPLETED' -or $finalStatus -eq 'PARTIAL' -or $finalStatus -eq 'FAILED') { break }
}
Assert-True ('R4 重试后生成完成 status=' + $finalStatus) ($finalStatus -eq 'COMPLETED')
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
$imgViews = @($r.json.data.images)
Assert-True 'R4b 全部图片 DONE 且 imageUrl 为 fr: 落地引用' `
    (@($imgViews | Where-Object { $_.status -eq 'DONE' -and $_.imageUrl -like 'fr:*' }).Count -eq 3)
Assert-True ('R4c PDF 自动合成（pdfUrl=' + $r.json.data.pdfUrl + '）') ($r.json.data.pdfUrl -like 'fr:*')
Assert-True 'R4d 任务无错误信息' ($null -eq $r.json.data.errorMsg -or [string]$r.json.data.errorMsg -eq '')
$firstImageId = $imgViews[0].id
if ($finalStatus -ne 'COMPLETED') {
    Write-Host ('===== 未完成，终止后续步骤。PASS ' + $script:Pass + ' / FAIL ' + $script:Fail)
    exit 1
}

# ---------- R5 教师下载 PDF 与图片 ----------
$tmpPdf = Join-Path $env:TEMP ('m5s2-retry-kg-' + $kgId + '.pdf')
$code = Get-Binary $teacher ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/pdf') $tmpPdf
$pdfMagic = $false
$pdfSize = 0
if ($code -eq 200 -and (Test-Path $tmpPdf)) {
    $b = [IO.File]::ReadAllBytes($tmpPdf); $pdfSize = $b.Length
    $pdfMagic = ($b.Length -gt 100 -and $b[0] -eq 0x25 -and $b[1] -eq 0x50 -and $b[2] -eq 0x44 -and $b[3] -eq 0x46)
}
Assert-True ('R5 教师下载 PDF http=' + $code + ' %PDF 魔数通过，大小=' + $pdfSize + ' 字节') ($code -eq 200 -and $pdfMagic)
$tmpImg = Join-Path $env:TEMP ('m5s2-retry-kg-img-' + $firstImageId + '.png')
$code = Get-Binary $teacher ('/api/v1/teacher/knowledge-graphs/images/' + $firstImageId + '/file') $tmpImg
$imgMagic = $false
$imgSize = 0
if ($code -eq 200 -and (Test-Path $tmpImg)) {
    $b = [IO.File]::ReadAllBytes($tmpImg); $imgSize = $b.Length
    $png = ($b[0] -eq 0x89 -and $b[1] -eq 0x50 -and $b[2] -eq 0x4E -and $b[3] -eq 0x47)
    $jpg = ($b[0] -eq 0xFF -and $b[1] -eq 0xD8)
    $imgMagic = ($b.Length -gt 1000 -and ($png -or $jpg))
}
Assert-True ('R5b 教师下载图片 http=' + $code + ' 魔数通过，大小=' + $imgSize + ' 字节') ($code -eq 200 -and $imgMagic)

# ---------- R6 下发 ----------
$r = Invoke-Api $teacher 'POST' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId + '/publish') $null
Assert-True ('R6 下发 http=' + $r.http) ($r.http -eq 200 -or $r.http -eq 204)
$r = Invoke-Api $teacher 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
Assert-True ('R6b publishStatus=' + $r.json.data.publishStatus) ($r.json.data.publishStatus -eq 'PUBLISHED')

# ---------- R7 学生查看 ----------
$r = Invoke-Api $student 'GET' '/api/v1/student/knowledge-graphs?page=1&size=10' $null
$inList = @($r.json.data.list | Where-Object { $_.id -eq $kgId })
Assert-True ('R7 学生列表包含已下发图解（共 ' + @($r.json.data.list).Count + ' 条）') ($r.http -eq 200 -and $inList.Count -eq 1)
$r = Invoke-Api $student 'GET' ('/api/v1/student/knowledge-graphs/' + $kgId) $null
Assert-True 'R7b 学生详情 http=200、overview 有值、pdfAvailable=true' `
    ($r.http -eq 200 -and $null -ne $r.json.data.overview -and $r.json.data.pdfAvailable -eq $true)
$stuPages = @($r.json.data.pages)
Assert-True ('R7c 详情 pages=' + $stuPages.Count + '，imageId 全部有值') `
    ($stuPages.Count -eq 3 -and @($stuPages | Where-Object { $null -eq $_.imageId }).Count -eq 0)
$stuImageId = $stuPages[0].imageId
$tmpImg2 = Join-Path $env:TEMP ('m5s2-retry-kg-stuimg-' + $stuImageId + '.png')
$code = Get-Binary $student ('/api/v1/student/knowledge-graphs/images/' + $stuImageId + '/file') $tmpImg2
Assert-True ('R7d 学生图片代理 http=' + $code) ($code -eq 200)
$tmpPdf2 = Join-Path $env:TEMP ('m5s2-retry-kg-stupdf-' + $kgId + '.pdf')
$code = Get-Binary $student ('/api/v1/student/knowledge-graphs/' + $kgId + '/pdf') $tmpPdf2
$stuPdfOk = $false
if ($code -eq 200 -and (Test-Path $tmpPdf2)) {
    $b = [IO.File]::ReadAllBytes($tmpPdf2); $stuPdfOk = ($b[0] -eq 0x25 -and $b[1] -eq 0x50)
}
Assert-True ('R7e 学生 PDF 代理 http=' + $code + ' 魔数通过') ($code -eq 200 -and $stuPdfOk)

# ---------- 权限负例 ----------
$r = Invoke-Api $student 'GET' ('/api/v1/teacher/knowledge-graphs/tasks/' + $kgId) $null
Assert-True ('R7f 学生调教师接口被拒绝 http=' + $r.http) ($r.http -eq 403)
$r = Invoke-Api $teacher 'GET' '/api/v1/student/knowledge-graphs' $null
Assert-True ('R7g 教师调学生接口被拒绝 http=' + $r.http) ($r.http -eq 403)

# ---------- R8 审计 ----------
$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$dbArgs = "--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e ""SELECT call_type, status, COUNT(*) FROM ai_audit_log WHERE call_type IN ('LLM_KG_PLAN','IMAGE_GENERATE') GROUP BY call_type, status;"""
$out = (cmd /c "`"$mysql`" $dbArgs 2>nul" | Where-Object { $_ -ne $null -and $_ -ne '' })
$planAudit = 0; $imgAudit = 0
foreach ($line in $out) {
    if ($line -match '^LLM_KG_PLAN\s+SUCCESS\s+(\d+)') { $planAudit = [int]$Matches[1] }
    if ($line -match '^IMAGE_GENERATE\s+SUCCESS\s+(\d+)') { $imgAudit = [int]$Matches[1] }
}
Write-Host '      审计汇总：'
foreach ($line in $out) { Write-Host ('        ' + $line) }
Assert-True ('R8 审计：LLM_KG_PLAN SUCCESS=' + $planAudit + '，IMAGE_GENERATE SUCCESS=' + $imgAudit) ($planAudit -ge 1 -and $imgAudit -ge 3)

Write-Host ''
Write-Host ('===== M5 第二步收尾冒烟：PASS ' + $script:Pass + ' / FAIL ' + $script:Fail + ' =====')
Write-Host ('任务 id=7 已完成全链路（图片×3 + PDF + 已下发），学生端可见')
if ($script:Fail -gt 0) { exit 1 } else { exit 0 }
