$env:JAVA_HOME = 'C:\Users\ASUS\devtools\jdk-21.0.2'
$env:DB_URL = 'jdbc:mysql://localhost:3306/smart_tutor_at?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = 'app_smart_tutor'
$env:DB_PASSWORD = '31994699'
$env:JWT_SECRET = 'dev-only-jwt-secret-7f3c9a1e-change-in-prod-0123456789abcdef'
Set-Location 'c:\Users\ASUS\Desktop\智能助学系统\backend'
& "$env:JAVA_HOME\bin\java.exe" -jar target\smartstudy-backend-0.1.0-SNAPSHOT.jar
