$ErrorActionPreference = 'Stop'
$base = 'http://localhost:8080'
$sess = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$body = [Text.Encoding]::UTF8.GetBytes('{"account":"tg_teacher1","password":"TgTest2026"}')
$resp = Invoke-WebRequest -Uri ($base + '/api/v1/auth/login') -Method POST -Body $body `
    -ContentType 'application/json; charset=utf-8' -WebSession $sess -UseBasicParsing
$token = (([Text.Encoding]::UTF8.GetString($resp.RawContentStream.ToArray())) | ConvertFrom-Json).data.token
$resp = Invoke-WebRequest -Uri ($base + '/api/v1/teacher/knowledge-graphs/status') -Method GET `
    -Headers @{ Authorization = ('Bearer ' + $token) } -UseBasicParsing
$text = [Text.Encoding]::UTF8.GetString($resp.RawContentStream.ToArray())
Write-Output '===== STATUS RAW JSON ====='
Write-Output $text
Write-Output '===== PARSE TEST ====='
try {
    $j = $text | ConvertFrom-Json
    Write-Output ('imageModelConfigured=' + $j.data.imageModelConfigured)
    Write-Output ('imageGenerationReady=' + $j.data.imageGenerationReady)
    Write-Output ('imageModelOptions count=' + @($j.data.imageModelOptions).Count)
} catch {
    Write-Output ('PARSE FAILED: ' + $_.Exception.Message)
}
