$env:JAVA_HOME = 'C:\Users\ASUS\devtools\jdk-21.0.2'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
Set-Location 'c:\Users\ASUS\Desktop\智能助学系统\backend'
& 'C:\Users\ASUS\devtools\apache-maven-3.9.9\bin\mvn.cmd' -o -q package -DskipTests
exit $LASTEXITCODE
