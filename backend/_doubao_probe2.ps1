# _doubao_probe2.ps1 —— 对比无效密钥响应，判断鉴权状态
$ErrorActionPreference = 'Continue'
$tmp = Join-Path $env:TEMP 'doubao_probe_out.txt'
$bodyFile = Join-Path $env:TEMP 'doubao_probe_body.json'

function Probe($url, $key, $tag) {
    '{"model":"doubao-seedream-4-0-250828","prompt":"a red circle","size":"1024x1024"}' | Out-File -FilePath $bodyFile -Encoding ascii
    $code = curl.exe -s -o $tmp -w '%{http_code}' -X POST $url `
        -H ('Authorization: Bearer ' + $key) -H 'Content-Type: application/json' `
        --data-binary ('@' + $bodyFile)
    $text = [IO.File]::ReadAllText($tmp)
    if ($text.Length -gt 200) { $text = $text.Substring(0, 200) }
    Write-Host ($tag + '  HTTP ' + $code)
    Write-Host ('  ' + $text)
}

$imgUrl = 'https://ark.cn-beijing.volces.com/api/v3/images/generations'

# 故意错误的密钥
Probe $imgUrl 'sk-invalid-key-for-comparison-123' 'invalid-key'
# 用户密钥
Probe $imgUrl 'VxCgNvLTE.ChBkWGtlbzVuYTVEbTk1SVZsEKeMxfkHGAEqEERrBiCuUEdZv61m0jUomsI.SVA0_a1V64T-GN4G7k9PtaybLQJZfe3vMtIPOx5KfpY1M0iz7FCLVg7xYVZhbEWIatnEHIbO19_FtvVH_cDo2AeZ' 'user-key'
# 无 Authorization 头
$code = curl.exe -s -o $tmp -w '%{http_code}' -X POST $imgUrl -H 'Content-Type: application/json' --data-binary ('@' + $bodyFile)
$text = [IO.File]::ReadAllText($tmp)
if ($text.Length -gt 200) { $text = $text.Substring(0, 200) }
Write-Host ('no-auth  HTTP ' + $code)
Write-Host ('  ' + $text)
