$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'

# ================ Helpers =================

function Invoke-Api {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Url,
        [string]$Body = '',
        [string]$Token = '',
        [string]$Csrf = '',
        $Session = $null,
        [hashtable]$ExtraHeaders = @{}
    )
    if (-not $Session) {
        $Session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    }
    $headers = @{}
    if ($Token) { $headers['Authorization'] = "Bearer $Token" }
    if ($Csrf)  { $headers['X-CSRF-Token']  = $Csrf }
    foreach ($k in $ExtraHeaders.Keys) { $headers[$k] = $ExtraHeaders[$k] }

    $params = @{
        Uri             = $Url
        Method          = $Method
        Headers         = $headers
        WebSession      = $Session
        UseBasicParsing = $true
    }
    # Always set JSON Content-Type for write methods (PowerShell defaults POST to form-urlencoded)
    $isWriteMethod = $Method -in @('POST','PUT','PATCH','DELETE')
    if ($Body) {
        $params['Body']        = $Body
        $params['ContentType'] = 'application/json; charset=utf-8'
    } elseif ($isWriteMethod) {
        $params['ContentType'] = 'application/json; charset=utf-8'
    }

    $code = 0; $text = ''
    try {
        $resp = Invoke-WebRequest @params
        $code = [int]$resp.StatusCode
        $text = $resp.Content
    } catch {
        if ($_.Exception.Response) {
            $code = [int]$_.Exception.Response.StatusCode
            $sr   = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
            $text = $sr.ReadToEnd()
        } else { throw }
    }

    $json = $null
    if ($text) { try { $json = $text | ConvertFrom-Json } catch { $json = $null } }
    return [pscustomobject]@{ Code = $code; Text = $text; Json = $json; Session = $Session }
}

function Get-Csrf {
    param($Session)
    $null = Invoke-Api -Method GET -Url ($base + '/api/v1/auth/me') -Session $Session
    foreach ($c in $Session.Cookies.GetCookies([Uri]$base)) {
        if ($c.Name -eq 'XSRF-TOKEN') { return $c.Value }
    }
    return ''
}

function Do-Login {
    param([string]$Account, [string]$Password)
    $s = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $body = @{ account = $Account; password = $Password } | ConvertTo-Json -Compress
    $r = Invoke-Api -Method POST -Url ($base + '/api/v1/auth/login') -Body $body -Session $s
    if ($r.Code -eq 200 -and $r.Json -and $r.Json.data -and $r.Json.data.token) {
        return [pscustomobject]@{
            Account = $Account; Session = $s;
            Jwt  = $r.Json.data.token
            Csrf = Get-Csrf -Session $s
            User = $r.Json.data.user
        }
    }
    return [pscustomobject]@{ Account = $Account; Session = $s; Jwt = ''; Csrf = ''; User = $null }
}

function Invoke-DB {
    param([string]$Sql)
    $env:MYSQL_PWD = '31994699'
    $exe = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
    $out = & $exe --user=app_smart_tutor --host=127.0.0.1 --port=3306 --database=smart_tutor --batch --raw --skip-column-names --execute=$Sql 2>$null
    return [string]($out | Select-Object -First 1).Trim()
}

$pass = 0; $fail = 0
function Step {
    param([string]$Label, [bool]$Ok, [string]$Extra = '')
    if ($Ok) {
        Write-Host ("  PASS {0}" -f $Label) -ForegroundColor Green
        $script:pass++
    } else {
        Write-Host ("  FAIL {0}  {1}" -f $Label, $Extra) -ForegroundColor Red
        $script:fail++
    }
}

function Assert-HttpCode {
    param([string]$Label, [int]$Expected, [int]$Actual, [string]$Body = '')
    Step -Label "$Label => HTTP $Expected" -Ok ($Expected -eq $Actual) -Extra "actual=$Actual body=$($Body.Substring(0,[Math]::Min(80,$Body.Length)))"
}

function Assert-ApiOk {
    param([string]$Label, $ApiResult, [int]$ExpectedHttp = 200)
    $httpOk = ($ApiResult.Code -eq $ExpectedHttp)
    $codeOk = ($ApiResult.Json -and $ApiResult.Json.code -eq 0)
    Step -Label $Label -Ok ($httpOk -and $codeOk) -Extra "http=$($ApiResult.Code) body=$($ApiResult.Text.Substring(0,[Math]::Min(80,$ApiResult.Text.Length)))"
}

# ================ START =================

Write-Host '============================================'
Write-Host '  FULL E2E SMOKE  2.1 -> 2.7'
Write-Host '============================================'

# ========== 2.1 Auth ==========
Write-Host "`n--- 2.1 Auth ---"
$admin   = Do-Login 'admin'   'Admin@2026'
$t1001   = Do-Login 't1001'   'Teacher2026'
$s1001   = Do-Login 's1001'   'Student2026'
Step 'admin login' ($admin.Jwt -ne '')
Step 't1001 login' ($t1001.Jwt -ne '')
Step 's1001 login' ($s1001.Jwt -ne '')

$me = Invoke-Api -Method GET -Url ($base + '/api/v1/auth/me') -Token $admin.Jwt -Csrf $admin.Csrf -Session $admin.Session
Step 'admin me=admin' ($me.Code -eq 200 -and $me.Json.data.account -eq 'admin')

# ========== 2.2 Admin ==========
Write-Host "`n--- 2.2 Admin ---"

# create class
$cls = Invoke-Api -Method POST -Url ($base + '/api/v1/admin/classes') `
    -Body (@{ name='SmokeClassA'; grade='GradeX'; schoolYear='2026-2027'; headTeacherId=$null } | ConvertTo-Json) `
    -Token $admin.Jwt -Csrf $admin.Csrf -Session $admin.Session
Assert-ApiOk -Label 'create class SmokeClassA' -ApiResult $cls
$classId = $cls.Json.data.id

# create teacher
$tBody = @{
    account        = 't_smoke'
    realName       = 'SmokeTeacher'
    role           = 'TEACHER'
    initialPassword= 'Teacher2026'
    classIds       = @()
} | ConvertTo-Json -Compress
$tNew = Invoke-Api -Method POST -Url ($base + '/api/v1/admin/users') -Body $tBody -Token $admin.Jwt -Csrf $admin.Csrf -Session $admin.Session
Assert-ApiOk -Label 'create teacher t_smoke' -ApiResult $tNew
$tNewId = if ($tNew.Json) { $tNew.Json.data.id } else { $null }

# create student
$sBody = @{
    account         = 's_smoke'
    realName        = 'SmokeStudent'
    role            = 'STUDENT'
    initialPassword = 'Student2026'
    classIds        = @()
} | ConvertTo-Json -Compress
$sNew = Invoke-Api -Method POST -Url ($base + '/api/v1/admin/users') -Body $sBody -Token $admin.Jwt -Csrf $admin.Csrf -Session $admin.Session
Assert-ApiOk -Label 'create student s_smoke' -ApiResult $sNew
$sNewId = if ($sNew.Json) { $sNew.Json.data.id } else { $null }

# update class head teacher via PUT /{id}
$updBody = @{ name='SmokeClassA'; grade='GradeX'; schoolYear='2026-2027'; headTeacherId=$tNewId } | ConvertTo-Json
$upd = Invoke-Api -Method PUT -Url ($base + "/api/v1/admin/classes/$classId") -Body $updBody -Token $admin.Jwt -Csrf $admin.Csrf -Session $admin.Session
Assert-ApiOk -Label 'update class headTeacherId' -ApiResult $upd

# add student to class
$memBody = @{ userId=$sNewId; memberRole='STUDENT' } | ConvertTo-Json
$mem = Invoke-Api -Method POST -Url ($base + "/api/v1/admin/classes/$classId/members") -Body $memBody -Token $admin.Jwt -Csrf $admin.Csrf -Session $admin.Session
Assert-ApiOk -Label 'add student to class' -ApiResult $mem

# add teacher to class_member (ClassScopeGuard requires member record, not headTeacherId)
$memTBody = @{ userId=$tNewId; memberRole='TEACHER' } | ConvertTo-Json
$memT = Invoke-Api -Method POST -Url ($base + "/api/v1/admin/classes/$classId/members") -Body $memTBody -Token $admin.Jwt -Csrf $admin.Csrf -Session $admin.Session
Assert-ApiOk -Label 'add teacher to class member' -ApiResult $memT

# login new users
$tSmoke = Do-Login 't_smoke' 'Teacher2026'
$sSmoke = Do-Login 's_smoke' 'Student2026'
Step 't_smoke login' ($tSmoke.Jwt -ne '')
Step 's_smoke login' ($sSmoke.Jwt -ne '')

# DB verify
Step 'DB: SmokeClassA exists' ((Invoke-DB "SELECT COUNT(*) FROM school_class WHERE name='SmokeClassA'") -eq '1')
Step 'DB: t_smoke+s_smoke exist' ((Invoke-DB "SELECT COUNT(*) FROM user WHERE account IN ('t_smoke','s_smoke')") -eq '2')
Step "DB: class_member for $classId>=1" ([int](Invoke-DB "SELECT COUNT(*) FROM class_member WHERE class_id=$classId") -ge 1)

# ========== 2.3 Knowledge ==========
Write-Host "`n--- 2.3 Knowledge ---"

$k1 = Invoke-Api -Method POST -Url ($base + '/api/v1/knowledge') `
    -Body (@{ parentId=$null; subject='MATH'; name='SmokeRoot'; level=1; sortNo=1 } | ConvertTo-Json) `
    -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
Assert-ApiOk -Label 'create knowledge SmokeRoot' -ApiResult $k1
$k1Id = if ($k1.Json) { $k1.Json.data.id } else { $null }

$k2 = Invoke-Api -Method POST -Url ($base + '/api/v1/knowledge') `
    -Body (@{ parentId=$k1Id; subject='MATH'; name='SmokeChild'; level=2; sortNo=1 } | ConvertTo-Json) `
    -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
Assert-ApiOk -Label 'create knowledge SmokeChild' -ApiResult $k2
$k2Id = if ($k2.Json) { $k2.Json.data.id } else { $null }

$tree = Invoke-Api -Method GET -Url ($base + '/api/v1/knowledge/tree') -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
Step 'knowledge tree 200' ($tree.Code -eq 200)

Step 'DB: 2 Smoke knowledge' ((Invoke-DB "SELECT COUNT(*) FROM knowledge WHERE name LIKE 'Smoke%'") -eq '2')

# ========== 2.4 Question ==========
Write-Host "`n--- 2.4 Question ---"

$qBody = @{
    subject      = 'MATH'
    questionType = 'SINGLE_CHOICE'
    stem         = 'SmokeQ: what is 1+1?'
    options      = @(@{ key='A'; content='1' }, @{ key='B'; content='2' }, @{ key='C'; content='3' }, @{ key='D'; content='4' })
    answer       = 'B'
    difficulty   = 2
    knowledgeIds = @($k2Id)
} | ConvertTo-Json -Depth 4

$q = Invoke-Api -Method POST -Url ($base + '/api/v1/questions') `
    -Body $qBody `
    -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
Assert-ApiOk -Label 'create question' -ApiResult $q
$qId = if ($q.Json) { $q.Json.data.id } else { $null }

if ($qId) {
    # generate variants (原题默认 APPROVED 无需审核，变式题一律 PENDING_REVIEW)
    $varBody = @{ count=1; knowledgeIds=@($k2Id) } | ConvertTo-Json -Compress
    $v = Invoke-Api -Method POST -Url ($base + "/api/v1/questions/$qId/variants") -Body $varBody -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
    Step 'create variant (may be mocked)' ($v.Code -eq 200) ($v.Text.Substring(0,[Math]::Min(60,$v.Text.Length)))

    # teacher reviews the generated variant (only PENDING_REVIEW questions can be reviewed)
    if ($v.Json -and $v.Json.data.variantIds -and $v.Json.data.variantIds.Count -gt 0) {
        $variantId = $v.Json.data.variantIds[0]
        $rev = Invoke-Api -Method POST -Url ($base + "/api/v1/questions/$variantId/review") `
            -Body (@{ decision='APPROVE'; comment='ok' } | ConvertTo-Json) `
            -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
        Assert-ApiOk -Label 'teacher review variant approve' -ApiResult $rev
    }
}

Step 'DB: Smoke question exists' ((Invoke-DB "SELECT COUNT(*) FROM question WHERE stem LIKE 'Smoke%'") -ge 1)

# ========== 2.5 Paper ==========
Write-Host "`n--- 2.5 Paper ---"

$p = Invoke-Api -Method POST -Url ($base + '/api/v1/papers') `
    -Body (@{ name='SmokePaper'; subject='MATH'; status='DRAFT' } | ConvertTo-Json) `
    -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
Assert-ApiOk -Label 'create paper' -ApiResult $p
$paperId = if ($p.Json) { $p.Json.data.id } else { $null }

if ($paperId -and $qId) {
    # set paper questions
    $items = @(@{ questionId=$qId; seq=1; score=100.0 })
    $itemsBody = @{ items=$items } | ConvertTo-Json -Depth 5
    $pqu = Invoke-Api -Method PUT -Url ($base + "/api/v1/papers/$paperId/questions") -Body $itemsBody -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
    Assert-ApiOk -Label 'set paper questions' -ApiResult $pqu

    # preview
    $pv = Invoke-Api -Method GET -Url ($base + "/api/v1/papers/$paperId/preview") -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
    Step 'paper preview 200' ($pv.Code -eq 200)
}

Step 'DB: SmokePaper exists' ((Invoke-DB "SELECT COUNT(*) FROM paper WHERE name='SmokePaper'") -eq '1')

# ========== 2.6 Assignment ==========
Write-Host "`n--- 2.6 Assignment ---"

$a = Invoke-Api -Method POST -Url ($base + '/api/v1/assignments') `
    -Body (@{
        classId     = $classId
        paperId     = $paperId
        title       = 'SmokeAssignment'
        description = 'E2E smoke'
        dueAt       = (Get-Date).AddDays(7).ToString('yyyy-MM-ddTHH:mm:ss')
        allowLate   = $true
    } | ConvertTo-Json) `
    -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
Assert-ApiOk -Label 'create assignment' -ApiResult $a
$aId = if ($a.Json) { $a.Json.data.id } else { $null }

if ($aId) {
    # publish
    $pub = Invoke-Api -Method POST -Url ($base + "/api/v1/assignments/$aId/publish") -Body '' -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
    Assert-ApiOk -Label 'publish assignment' -ApiResult $pub

    # student start submission (POST /assignments/{id}/submissions -> 201)
    $sub = Invoke-Api -Method POST -Url ($base + "/api/v1/assignments/$aId/submissions") -Body '{}' -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
    Assert-HttpCode -Label 'student create submission' -Expected 201 -Actual $sub.Code -Body $sub.Text
    $subId = if ($sub.Json -and $sub.Json.data) { $sub.Json.data.submissionId } else { $null }
    if (-not $subId -and $sub.Json -and $sub.Json.data) { $subId = $sub.Json.data.id }

    if ($subId) {
        # student save answer (PUT /submissions/{subId}/answers)
        $ansBody = @{ answers = @(@{ questionId=$qId; answerType='OPTION'; studentAnswer='B' }) } | ConvertTo-Json -Depth 5
        $ans = Invoke-Api -Method PUT -Url ($base + "/api/v1/submissions/$subId/answers") -Body $ansBody -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
        Assert-ApiOk -Label 'student save answers' -ApiResult $ans

        # student final submit (POST /submissions/{subId}/submit -> 202 ACCEPTED; pass null body so request=null)
        $fin = Invoke-Api -Method POST -Url ($base + "/api/v1/submissions/$subId/submit") -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
        Assert-HttpCode -Label 'student final submit' -Expected 202 -Actual $fin.Code -Body $fin.Text

        # wait a moment for async grading
        Start-Sleep -Milliseconds 1500

        # check submission detail to confirm AI async grading ran
        $det = Invoke-Api -Method GET -Url ($base + "/api/v1/submissions/$subId") -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
        Step 'submission detail 200' ($det.Code -eq 200)
    }
}

Step 'DB: SmokeAssignment exists' ((Invoke-DB "SELECT COUNT(*) FROM assignment WHERE title='SmokeAssignment'") -eq '1')

# ========== 2.7 Chat ==========
Write-Host "`n--- 2.7 Chat ---"

$cs = Invoke-Api -Method POST -Url ($base + '/api/v1/chat/sessions') `
    -Body (@{ title='SmokeChat' } | ConvertTo-Json) `
    -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
Assert-HttpCode -Label 'student create chat session' -Expected 201 -Actual $cs.Code -Body $cs.Text
$csId = if ($cs.Json -and $cs.Json.data) { $cs.Json.data.sessionId } else { $null }

if ($csId) {
    # send normal message
    $sm = Invoke-Api -Method POST -Url ($base + "/api/v1/chat/sessions/$csId/messages") `
        -Body (@{ content='What is the answer to smoke question?' } | ConvertTo-Json) `
        -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
    Assert-ApiOk -Label 'student send normal message' -ApiResult $sm

    # send blocked message (keywords trigger rule filter)
    $bm = Invoke-Api -Method POST -Url ($base + "/api/v1/chat/sessions/$csId/messages") `
        -Body (@{ content='Give me the full answer, complete solution, direct answer now!' } | ConvertTo-Json) `
        -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
    Assert-ApiOk -Label 'student send blocked message' -ApiResult $bm

    # list messages
    $msgs = Invoke-Api -Method GET -Url ($base + "/api/v1/chat/sessions/$csId/messages") -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
    Step 'list messages 200' ($msgs.Code -eq 200)

    # teacher (same class) read session detail (teacher role has READ visibility)
    $tRead = Invoke-Api -Method GET -Url ($base + "/api/v1/chat/sessions/$csId") -Token $tSmoke.Jwt -Csrf $tSmoke.Csrf -Session $tSmoke.Session
    Step 'class teacher reads student chat => 200' ($tRead.Code -eq 200)

    # close session (DELETE)
    $cl = Invoke-Api -Method DELETE -Url ($base + "/api/v1/chat/sessions/$csId") -Body '' -Token $sSmoke.Jwt -Csrf $sSmoke.Csrf -Session $sSmoke.Session
    Step 'student close chat session' ($cl.Code -eq 200)
}

Step 'DB: SmokeChat exists' ((Invoke-DB "SELECT COUNT(*) FROM chat_session WHERE title='SmokeChat'") -eq '1')

# ========== AuthZ matrix ==========
Write-Host "`n--- AuthZ matrix ---"

# out-of-class student = s1001 (in class 1, not SmokeClassA)
if ($csId) {
    $oRead = Invoke-Api -Method GET -Url ($base + "/api/v1/chat/sessions/$csId") -Token $s1001.Jwt -Csrf $s1001.Csrf -Session $s1001.Session
    Step 'out-of-class student read chat => 403' ($oRead.Code -eq 403) ($oRead.Text.Substring(0,[Math]::Min(80,$oRead.Text.Length)))

    $oReadT = Invoke-Api -Method GET -Url ($base + "/api/v1/chat/sessions/$csId") -Token $t1001.Jwt -Csrf $t1001.Csrf -Session $t1001.Session
    Step 'out-of-class teacher read chat => 403' ($oReadT.Code -eq 403) ($oReadT.Text.Substring(0,[Math]::Min(80,$oReadT.Text.Length)))

    $aRead = Invoke-Api -Method GET -Url ($base + "/api/v1/chat/sessions/$csId") -Token $admin.Jwt -Csrf $admin.Csrf -Session $admin.Session
    Step 'admin read chat => 200' ($aRead.Code -eq 200)
}

# ========== CSRF negative ==========
Write-Host "`n--- CSRF negative ---"

# new session: login admin, GET /me sets XSRF cookie, then POST without X-CSRF-Token header
$nSess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$nLg   = Invoke-Api -Method POST -Url ($base + '/api/v1/auth/login') -Body (@{ account='admin'; password='Admin@2026' } | ConvertTo-Json) -Session $nSess
$nJwt  = $nLg.Json.data.token
$null  = Invoke-Api -Method GET -Url ($base + '/api/v1/auth/me') -Token $nJwt -Session $nSess   # sets XSRF cookie

$noCsrf = Invoke-Api -Method POST -Url ($base + '/api/v1/admin/classes') `
    -Body (@{ name='NoCsrfClass'; grade='X'; schoolYear='2026'; headTeacherId=$null } | ConvertTo-Json) `
    -Token $nJwt -Session $nSess   # NO X-CSRF-Token header!
Step 'POST without CSRF => 403' ($noCsrf.Code -eq 403) ("code=$($noCsrf.Code) body=$($noCsrf.Text.Substring(0,[Math]::Min(80,$noCsrf.Text.Length)))")

# ========== DB summary ==========
Write-Host "`n--- DB summary ---"
Write-Host 'user count        :' (Invoke-DB 'SELECT COUNT(*) FROM user')
Write-Host 'school_class      :' (Invoke-DB 'SELECT COUNT(*) FROM school_class')
Write-Host 'knowledge         :' (Invoke-DB 'SELECT COUNT(*) FROM knowledge')
Write-Host 'question          :' (Invoke-DB 'SELECT COUNT(*) FROM question')
Write-Host 'paper             :' (Invoke-DB 'SELECT COUNT(*) FROM paper')
Write-Host 'assignment        :' (Invoke-DB 'SELECT COUNT(*) FROM assignment')
Write-Host 'submission        :' (Invoke-DB 'SELECT COUNT(*) FROM submission')
Write-Host 'chat_session      :' (Invoke-DB 'SELECT COUNT(*) FROM chat_session')
Write-Host 'chat_message      :' (Invoke-DB 'SELECT COUNT(*) FROM chat_message')
Write-Host 'ai_audit_log      :' (Invoke-DB 'SELECT COUNT(*) FROM ai_audit_log')
Write-Host 'web_operation_log :' (Invoke-DB 'SELECT COUNT(*) FROM web_operation_log')
Write-Host 'blocked messages  :' (Invoke-DB 'SELECT COUNT(*) FROM chat_message WHERE blocked=1')
Write-Host 'BLOCKED audit     :' (Invoke-DB "SELECT COUNT(*) FROM ai_audit_log WHERE error_code='RULE_BLOCK'")

Write-Host "`n============================================"
Write-Host ("  RESULT: pass={0}  fail={1}" -f $pass, $fail) -ForegroundColor $(if($fail -eq 0){'Green'}else{'Red'})
Write-Host "============================================"

if ($fail -gt 0) { exit 1 }
