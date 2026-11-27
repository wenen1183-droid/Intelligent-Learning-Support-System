# _doubao_probe.ps1 —— 逐个探测豆包可用模型 ID
$ErrorActionPreference = 'Continue'
$key = 'VxCgNvLTE.ChBkWGtlbzVuYTVEbTk1SVZsEKeMxfkHGAEqEERrBiCuUEdZv61m0jUomsI.SVA0_a1V64T-GN4G7k9PtaybLQJZfe3vMtIPOx5KfpY1M0iz7FCLVg7xYVZhbEWIatnEHIbO19_FtvVH_cDo2AeZ'
$tmp = Join-Path $env:TEMP 'doubao_probe_out.txt'
$bodyFile = Join-Path $env:TEMP 'doubao_probe_body.json'

function Probe($url, $body, $tag) {
    $body | Out-File -FilePath $bodyFile -Encoding ascii
    $code = curl.exe -s -o $tmp -w '%{http_code}' -X POST $url `
        -H ('Authorization: Bearer ' + $key) -H 'Content-Type: application/json' `
        --data-binary ('@' + $bodyFile)
    $text = [IO.File]::ReadAllText($tmp)
    if ($text.Length -gt 220) { $text = $text.Substring(0, 220) + '...' }
    Write-Host ($tag + '  HTTP ' + $code + '  ' + $text)
}

$imgUrl = 'https://ark.cn-beijing.volces.com/api/v3/images/generations'
$chatUrl = 'https://ark.cn-beijing.volces.com/api/v3/chat/completions'

# 图像模型候选
Probe $imgUrl '{"model":"doubao-seedream-3-0-t2i-250415","prompt":"a red circle","size":"1024x1024","response_format":"url"}' 'seedream-3.0-t2i'
Probe $imgUrl '{"model":"doubao-seedream-4-0-250828","prompt":"a red circle","size":"1024x1024","response_format":"url"}' 'seedream-4.0'
# 文本模型候选（验证密钥是否开通文本模型）
Probe $chatUrl '{"model":"doubao-seed-1.6-flash-250828","messages":[{"role":"user","content":"hi"}],"max_tokens":5}' 'seed-1.6-flash'
Probe $chatUrl '{"model":"doubao-1.5-pro-32k-250115","messages":[{"role":"user","content":"hi"}],"max_tokens":5}' 'doubao-1.5-pro'
