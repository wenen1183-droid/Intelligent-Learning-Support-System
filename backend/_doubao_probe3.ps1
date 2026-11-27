# _doubao_probe3.ps1 —— 解析账号可用模型清单（重点：图像生成）
$ErrorActionPreference = 'Stop'
$key = 'VxCgNvLTE.ChBkWGtlbzVuYTVEbTk1SVZsEKeMxfkHGAEqEERrBiCuUEdZv61m0jUomsI.SVA0_a1V64T-GN4G7k9PtaybLQJZfe3vMtIPOx5KfpY1M0iz7FCLVg7xYVZhbEWIatnEHIbO19_FtvVH_cDo2AeZ'
$tmp = Join-Path $env:TEMP 'doubao_models.json'

$code = curl.exe -s -o $tmp -w '%{http_code}' 'https://ark.cn-beijing.volces.com/api/v3/models' -H ('Authorization: Bearer ' + $key)
Write-Host ('HTTP ' + $code + '  模型总数：' + @(((Get-Content $tmp -Raw | ConvertFrom-Json).data)).Count)
Write-Host ''
Write-Host '=== 图像生成模型（ImageGeneration / images API）==='
foreach ($m in ((Get-Content $tmp -Raw | ConvertFrom-Json).data)) {
    if ($m.domain -eq 'ImageGeneration' -or $m.api_supported.'images/generations') {
        Write-Host ('  ' + $m.id + '  [' + $m.name + ']  status=' + $m.status)
    }
}
Write-Host ''
Write-Host '=== 其他模型（按 domain）==='
foreach ($m in ((Get-Content $tmp -Raw | ConvertFrom-Json).data)) {
    if ($m.domain -ne 'ImageGeneration' -and -not $m.api_supported.'images/generations') {
        Write-Host ('  ' + $m.id + '  [' + $m.name + ']  domain=' + $m.domain)
    }
}
