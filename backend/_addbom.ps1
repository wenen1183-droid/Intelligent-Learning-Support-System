param([string]$Path)
$b = [IO.File]::ReadAllBytes($Path)
if ($b.Length -lt 3 -or $b[0] -ne 0xEF -or $b[1] -ne 0xBB -or $b[2] -ne 0xBF) {
    [IO.File]::WriteAllBytes($Path, [byte[]](0xEF, 0xBB, 0xBF) + $b)
    Write-Output 'BOM-ADDED'
} else {
    Write-Output 'BOM-OK'
}
