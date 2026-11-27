# =====================================================================
# _m_mathq_retest.ps1 —— S7 部分正确作答单点复验（修正作答构造后）
# 复用已有作业 id=3（题目 12-19），tg_student2 第二次提交（attemptNo 2）。
# 部分正确作答 = 实质性正确第一步 + 未完成求解（按用户规范）。
# =====================================================================
$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'

function Read-BodyUtf8($response) {
    if ($response.RawContentStream) {
        $response.RawContentStream.Position = 0
        $sr = New-Object IO.StreamReader($response.RawContentStream, [Text.Encoding]::UTF8)
        return $sr.ReadToEnd()
    }
    return [string]$response.Content
}

$sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$body = [Text.Encoding]::UTF8.GetBytes('{"account":"tg_student2","password":"TgTest2026"}')
$resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body $body -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
$token = ((Read-BodyUtf8 $resp) | ConvertFrom-Json).data.token
# 调用 CSRF 接口让服务器签发 XSRF-TOKEN Cookie
$null = Invoke-WebRequest -Uri ($base + '/api/v1/auth/csrf') -WebSession $sess -UseBasicParsing
$csrf = ''
foreach ($c in $sess.Cookies.GetCookies([Uri]$base)) { if ($c.Name -eq 'XSRF-TOKEN') { $csrf = $c.Value; break } }
$H = @{ Authorization = "Bearer $token"; 'X-CSRF-Token' = $csrf }
function Api($method, $path, $obj) {
    $b = $null
    if ($null -ne $obj) { $b = [Text.Encoding]::UTF8.GetBytes(($obj | ConvertTo-Json -Depth 6)) }
    $r = Invoke-WebRequest -Uri ($base + $path) -Method $method -Body $b -ContentType 'application/json; charset=utf-8' -Headers $H -WebSession $sess -UseBasicParsing
    return (Read-BodyUtf8 $r | ConvertFrom-Json)
}

# 创建第二次提交（attemptNo 2）
$j = Api 'POST' '/api/v1/assignments/3/submissions' @{}
$sid = $j.data.submissionId
Write-Host ("提交创建: submissionId=$sid attemptNo=$($j.data.attemptNo)")

# 作答：填空(12/14/18)与判断(13)正确，单选(17/19)错误，简答(15/16)实质性部分正确
$answers = @(
    @{ questionId = 12; answerType = 'TEXT'; studentAnswer = '25' }
    @{ questionId = 13; answerType = 'TEXT'; studentAnswer = '错' }
    @{ questionId = 14; answerType = 'TEXT'; studentAnswer = 'x = 7' }
    @{ questionId = 15; answerType = 'TEXT'; studentAnswer = '两边同时减去 3，得 9x = 99。后面不会做了。' }
    @{ questionId = 16; answerType = 'TEXT'; studentAnswer = '两式相加得 2x = 6，但我不会继续求 y。' }
    @{ questionId = 17; answerType = 'OPTION'; studentAnswer = 'Z' }
    @{ questionId = 18; answerType = 'TEXT'; studentAnswer = '35' }
    @{ questionId = 19; answerType = 'OPTION'; studentAnswer = 'Z' }
)
$j = Api 'POST' ("/api/v1/submissions/$sid/submit") @{ answers = $answers }
Write-Host ("交卷: code=$($j.code)")

Start-Sleep -Seconds 20
$j = Api 'GET' "/api/v1/submissions/$sid"
$d = $j.data
Write-Host ("状态: $($d.status)  总分: $($d.totalScore)/$($d.maxScore)")
foreach ($it in $d.items) {
    Write-Host ("  题$($it.questionId) [$($it.questionType)] 得分=$($it.score)/$($it.maxScore)  点评=$($it.aiAnalysis)")
}
$shortScore = 0.0
foreach ($it in ($d.items | Where-Object { $_.questionType -eq 'SHORT_ANSWER' })) { $shortScore += [double]$it.score }
if ($shortScore -gt 0 -and $shortScore -lt 20) {
    Write-Host ("PASS  S7c 部分正确简答得分=$shortScore（0 < 得分 < 20）") -ForegroundColor Green
} else {
    Write-Host ("FAIL  S7c 部分正确简答得分=$shortScore（期望 0 < 得分 < 20）") -ForegroundColor Red
}
