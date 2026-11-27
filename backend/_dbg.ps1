$ErrorActionPreference = 'Continue'
$base = 'http://localhost:8080'

# --- Step 1: Login admin ---
$sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
try {
    $resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body '{"account":"admin","password":"Admin@2026"}' -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
    $loginCode = [int]$resp.StatusCode
    $txt = $resp.Content
} catch {
    $loginCode = [int]$_.Exception.Response.StatusCode
    $sr = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
    $txt = $sr.ReadToEnd()
}
Write-Host "Step1 login code=$loginCode"
Write-Host "Step1 login body first80=$($txt.Substring(0,[Math]::Min(80,$txt.Length)))"

# --- Step 2: Parse JSON directly ---
$j = $txt | ConvertFrom-Json
Write-Host "Step2 j type=$($j.GetType().FullName)"
Write-Host "Step2 j.code=$($j.code)"
Write-Host "Step2 j.data type=$($j.data.GetType().FullName)"
Write-Host "Step2 j.data.token first30=$($j.data.token.Substring(0,30))"
$token = $j.data.token
Write-Host "Step2 TOKEN OK len=$($token.Length)"

# --- Step 3: Get CSRF token ---
try {
    $null = Invoke-WebRequest -Uri ($base + '/api/v1/auth/me') -Method GET -WebSession $sess -UseBasicParsing
} catch {}
$csrf = ''
foreach ($c in $sess.Cookies.GetCookies([Uri]$base)) {
    if ($c.Name -eq 'XSRF-TOKEN') { $csrf = $c.Value; break }
}
Write-Host "Step3 csrf first10=$($csrf.Substring(0,[Math]::Min(10,$csrf.Length)))"

# --- Step 4: Create class ---
try {
    $resp = Invoke-WebRequest -Uri ($base + '/api/v1/admin/classes') -Method POST -Body '{"name":"SmokeNewClass","grade":"GradeX","schoolYear":"2026-2027","headTeacherId":null}' -ContentType 'application/json; charset=utf-8' -Headers @{'Authorization'="Bearer $token"; 'X-CSRF-Token'=$csrf} -WebSession $sess -UseBasicParsing
    $cc = [int]$resp.StatusCode; $ct = $resp.Content
} catch {
    $cc = [int]$_.Exception.Response.StatusCode
    $sr = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
    $ct = $sr.ReadToEnd()
}
Write-Host "Step4 create class code=$cc"
Write-Host "Step4 create class body=$ct"

Write-Host '=== DONE ==='
