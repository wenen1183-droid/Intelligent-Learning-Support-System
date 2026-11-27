# _doubao_probe4.ps1 —— 真实验证豆包 Seedream 图像生成（中文教学图测试）
$ErrorActionPreference = 'Continue'
$key = 'VxCgNvLTE.ChBkWGtlbzVuYTVEbTk1SVZsEKeMxfkHGAEqEERrBiCuUEdZv61m0jUomsI.SVA0_a1V64T-GN4G7k9PtaybLQJZfe3vMtIPOx5KfpY1M0iz7FCLVg7xYVZhbEWIatnEHIbO19_FtvVH_cDo2AeZ'
$tmp = Join-Path $env:TEMP 'doubao_img_out.json'
$bodyFile = Join-Path $env:TEMP 'doubao_img_body.json'

$body = @{
    model = 'doubao-seedream-5-0-flash-260915'
    prompt = '一张简洁的初中数学教学示意图：数轴上标注 -3、0、3 三个点，用箭头标出绝对值的概念，白底黑字，中文标注'
    size = '1024x1024'
    response_format = 'url'
} | ConvertTo-Json -Compress
[IO.File]::WriteAllText($bodyFile, $body, (New-Object Text.UTF8Encoding($false)))

$sw = [Diagnostics.Stopwatch]::StartNew()
$code = curl.exe -s -o $tmp -w '%{http_code}' -X POST 'https://ark.cn-beijing.volces.com/api/v3/images/generations' `
    -H ('Authorization: Bearer ' + $key) -H 'Content-Type: application/json; charset=utf-8' `
    --data-binary ('@' + $bodyFile)
$sw.Stop()
Write-Host ('HTTP ' + $code + '  耗时 ' + $sw.ElapsedMilliseconds + 'ms')

$json = Get-Content $tmp -Raw -Encoding UTF8 | ConvertFrom-Json
if ($code -eq '200') {
    $d = $json.data[0]
    Write-Host ('返回图片数：' + @($json.data).Count)
    if ($d.url) { Write-Host ('图片 URL（前 120 字符）：' + $d.url.Substring(0, [Math]::Min(120, $d.url.Length))) }
    if ($d.size) { Write-Host ('尺寸：' + $d.size) }
    if ($d.b64_json) { Write-Host '返回 b64_json（base64）' }
} else {
    Write-Host ($json | ConvertTo-Json -Depth 5)
}
