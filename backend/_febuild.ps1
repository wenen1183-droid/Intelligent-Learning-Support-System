$env:Path = "C:\Users\ASUS\devtools\nodejs;$env:Path"
Set-Location 'c:\Users\ASUS\Desktop\智能助学系统\frontend'
& 'C:\Users\ASUS\devtools\nodejs\npm.cmd' run build
exit $LASTEXITCODE
