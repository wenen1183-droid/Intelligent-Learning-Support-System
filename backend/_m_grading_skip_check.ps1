# =====================================================================
# _m_grading_skip_check.ps1 —— 验证后端 GRADING 状态提交不可进入教师批改任务
# 使用冒烟脚本自建的测试提交 sid=28：临时置为 GRADING → 调接口 → 还原 DRAFT
# =====================================================================
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'
$mysql = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'

function New-WebSession() { New-Object Microsoft.PowerShell.Commands.WebRequestSession }

function Login-Account($account, $password) {
    $sess = New-WebSession
    $body = [Text.Encoding]::UTF8.GetBytes(('{"account":"' + $account + '","password":"' + $password + '"}'))
    $resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body $body `
        -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
    $token = ((($resp.Content) | ConvertFrom-Json)).data.token
    try { $null = Invoke-WebRequest -Uri ($base + '/api/v1/auth/me') -Method GET `
        -Headers @{ Authorization = "Bearer $token" } -WebSession $sess -UseBasicParsing } catch {}
    $csrf = ''
    foreach ($c in $sess.Cookies.GetCookies([Uri]$base)) {
        if ($c.Name -eq 'XSRF-TOKEN') { $csrf = $c.Value; break }
    }
    return @{ sess = $sess; token = $token; csrf = $csrf }
}

function Invoke-Sql($sql) {
    $psi = New-Object Diagnostics.ProcessStartInfo
    $psi.FileName = $mysql
    $psi.Arguments = ("--host=127.0.0.1 -uapp_smart_tutor -p31994699 smart_tutor_at --default-character-set=utf8mb4 -N -e """ + $sql + """")
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.UseShellExecute = $false
    $p = [Diagnostics.Process]::Start($psi)
    $outText = $p.StandardOutput.ReadToEnd()
    $p.WaitForExit()
    return $outText.Trim()
}

# sid=28 为冒烟脚本 K10 自建的 DRAFT 测试提交
$sid = 28
$before = Invoke-Sql ("SELECT status FROM submission WHERE id=" + $sid + ";")
Write-Host ('前置状态：sid=' + $sid + ' status=' + $before)
if ($before -ne 'DRAFT') { Write-Host '前置状态异常，退出'; exit 1 }

$null = Invoke-Sql ("UPDATE submission SET status='GRADING' WHERE id=" + $sid + ";")
try {
    $teacher = Login-Account 'tg_teacher1' 'TgTest2026'
    $headers = @{ Authorization = ('Bearer ' + $teacher.token); 'X-CSRF-Token' = $teacher.csrf }
    $reqBody = [Text.Encoding]::UTF8.GetBytes(('{"submissionIds":[' + $sid + ']}'))
    $resp = Invoke-WebRequest -Uri ($base + '/api/v1/teacher/grade-tasks') -Method POST -Body $reqBody `
        -ContentType 'application/json; charset=utf-8' -Headers $headers -WebSession $teacher.sess -UseBasicParsing
    $stream = $resp.RawContentStream
    $stream.Position = 0
    $sr = New-Object IO.StreamReader($stream, [Text.Encoding]::UTF8)
    $text = $sr.ReadToEnd()
    $json = ($text | ConvertFrom-Json)
    $skipped = @($json.data.skipped)
    Write-Host ('HTTP ' + [int]$resp.StatusCode + ' skipped 数量=' + $skipped.Count)
    foreach ($s in $skipped) { Write-Host ('skipped -> submissionId=' + $s.submissionId + ' reason=' + $s.reason) }
    $ok = ($skipped.Count -ge 1 -and $skipped[0].reason -match '自动批改进行中')
    if ($ok) { Write-Host 'PASS  GRADING 提交被拒绝进入教师批改任务' -ForegroundColor Green }
    else { Write-Host 'FAIL  未出现预期 skip 原因' -ForegroundColor Red }
} finally {
    $null = Invoke-Sql ("UPDATE submission SET status='DRAFT' WHERE id=" + $sid + ";")
    $after = Invoke-Sql ("SELECT status FROM submission WHERE id=" + $sid + ";")
    Write-Host ('已还原：sid=' + $sid + ' status=' + $after)
}
