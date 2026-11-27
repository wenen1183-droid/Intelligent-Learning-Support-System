# _doubao_probe5.ps1 —— 逐一探测账号已开通的模型
$ErrorActionPreference = 'Continue'
$key = 'VxCgNvLTE.ChBkWGtlbzVuYTVEbTk1SVZsEKeMxfkHGAEqEERrBiCuUEdZv61m0jUomsI.SVA0_a1V64T-GN4G7k9PtaybLQJZfe3vMtIPOx5KfpY1M0iz7FCLVg7xYVZhbEWIatnEHIbO19_FtvVH_cDo2AeZ'
$tmp = Join-Path $env:TEMP 'doubao_probe_out.json'
$bodyFile = Join-Path $env:TEMP 'doubao_probe_body.json'
$noBom = New-Object Text.UTF8Encoding($false)

function ImgProbe($model) {
    $body = @{ model = $model; prompt = 'a red circle'; size = '1024x1024'; response_format = 'url' } | ConvertTo-Json -Compress
    [IO.File]::WriteAllText($bodyFile, $body, $noBom)
    $code = curl.exe -s -o $tmp -w '%{http_code}' -X POST 'https://ark.cn-beijing.volces.com/api/v3/images/generations' `
        -H ('Authorization: Bearer ' + $key) -H 'Content-Type: application/json' `
        --data-binary ('@' + $bodyFile)
    $t = [IO.File]::ReadAllText($tmp)
    $msg = ''
    try { $j = $t | ConvertFrom-Json; if ($j.error) { $msg = $j.error.code + ': ' + $j.error.message.Substring(0, [Math]::Min(80, $j.error.message.Length)) } else { $msg = 'OK url=' + $j.data[0].url.Substring(0, [Math]::Min(60, $j.data[0].url.Length)) } } catch { $msg = $t.Substring(0, [Math]::Min(100, $t.Length)) }
    Write-Host ('[IMG] ' + $model + '  HTTP ' + $code + '  ' + $msg)
}

function ChatProbe($model) {
    $body = @{ model = $model; messages = @(@{ role = 'user'; content = 'hi' }); max_tokens = 5 } | ConvertTo-Json -Compress
    [IO.File]::WriteAllText($bodyFile, $body, $noBom)
    $code = curl.exe -s -o $tmp -w '%{http_code}' -X POST 'https://ark.cn-beijing.volces.com/api/v3/chat/completions' `
        -H ('Authorization: Bearer ' + $key) -H 'Content-Type: application/json' `
        --data-binary ('@' + $bodyFile)
    $t = [IO.File]::ReadAllText($tmp)
    $msg = ''
    try { $j = $t | ConvertFrom-Json; if ($j.error) { $msg = $j.error.code + ': ' + $j.error.message.Substring(0, [Math]::Min(80, $j.error.message.Length)) } else { $msg = 'OK' } } catch { $msg = $t.Substring(0, [Math]::Min(100, $t.Length)) }
    Write-Host ('[CHAT] ' + $model + '  HTTP ' + $code + '  ' + $msg)
}

ImgProbe 'doubao-seedream-5-0-pro-260628'
ImgProbe 'doubao-seedream-4-0-20260415'
ImgProbe 'doubao-seedream-4-5-251128'
ChatProbe 'doubao-seed-2-1-lite-260915'
ChatProbe 'deepseek-v4-1-flash-economy-261017'
