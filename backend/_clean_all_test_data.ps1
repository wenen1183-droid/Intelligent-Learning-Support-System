# Clear all three-end test data, keeping accounts, classes, knowledge,
# model configuration and the earliest 10 active non-variant parent questions.
# Reads DB settings from _run.ps1 (preferred) or .env at runtime.

param([switch]$Yes)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$OutputEncoding = [Console]::OutputEncoding

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$runFile = Join-Path $root '_run.ps1'
$envFile = Join-Path $root '.env'
$sqlFile = Join-Path $root 'clean_all_test_data.sql'
$script:exitCode = 0

function Get-Setting([string]$name) {
    $patterns = @(
        ('^\s*(?:export\s+)?\$env:' + [regex]::Escape($name) + '\s*=\s*(.+)$'),
        ('^\s*(?:export\s+)?' + [regex]::Escape($name) + '\s*=\s*(.+)$')
    )
    foreach ($file in @($runFile, $envFile)) {
        if (-not (Test-Path -LiteralPath $file)) { continue }
        foreach ($line in [System.IO.File]::ReadAllLines($file)) {
            foreach ($pattern in $patterns) {
                if ($line -match $pattern) {
                    $value = $Matches[1].Trim()
                    if ($value.Length -ge 2 -and
                        ((($value[0] -eq "'") -and ($value[-1] -eq "'")) -or
                         (($value[0] -eq '"') -and ($value[-1] -eq '"')))) {
                        $value = $value.Substring(1, $value.Length - 2)
                    }
                    if ($value) { return $value }
                }
            }
        }
    }
    throw "Missing setting '$name' in _run.ps1 / .env"
}

function Find-Tool([string]$fileName) {
    $candidates = @(
        (Join-Path 'C:\Program Files\MySQL\MySQL Server 8.0\bin' $fileName),
        (Join-Path 'C:\Program Files (x86)\MySQL\MySQL Server 8.0\bin' $fileName)
    )
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    $cmd = Get-Command $fileName -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    throw "Cannot find $fileName, please check the MySQL installation path."
}

$logFile = Join-Path $root ("clean-all-result-{0}.log" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
Start-Transcript -Path $logFile | Out-Null

try {
    $dbUrl = Get-Setting 'DB_URL'
    $dbUser = Get-Setting 'DB_USERNAME'
    $dbPassword = Get-Setting 'DB_PASSWORD'

    if ($dbUrl -notmatch 'jdbc:mysql://([^/:?]+)(?::(\d+))?/([^?]+)') {
        throw "Cannot parse DB_URL: $dbUrl"
    }
    $dbHost = $Matches[1]
    $dbPort = if ($Matches[2]) { $Matches[2] } else { '3306' }
    $dbName = $Matches[3]

    $mysqlExe = Find-Tool 'mysql.exe'
    $dumpExe = Find-Tool 'mysqldump.exe'

    Write-Host "Database : $dbName"
    Write-Host "Server   : $dbHost`:$dbPort"
    Write-Host "Account  : $dbUser"
    Write-Host ""

    $env:MYSQL_PWD = $dbPassword

    # ---------- 0. show the 10 questions that will be kept ----------
    Write-Host 'Parent questions that will be kept (earliest 10, active, non-variant):'
    & $mysqlExe "--host=$dbHost" "--port=$dbPort" "--user=$dbUser" `
        '--default-character-set=utf8mb4' $dbName '-e' `
        "SELECT id, subject, question_type, LEFT(stem, 40) AS stem FROM question WHERE source_type <> 'VARIANT' AND status = 1 ORDER BY id ASC LIMIT 10;"
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to read parent questions (exit code $LASTEXITCODE)."
    }
    Write-Host ''

    # ---------- 1. full backup ----------
    $backupDir = Join-Path $root 'db-backup'
    New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $backupFile = Join-Path $backupDir "before-clean-all-$stamp.sql"

    Write-Host 'Backing up database, please wait...'
    & $dumpExe "--host=$dbHost" "--port=$dbPort" "--user=$dbUser" `
        '--default-character-set=utf8mb4' '--single-transaction' '--no-tablespaces' `
        '--set-gtid-purged=OFF' '--skip-triggers' '--skip-routines' '--skip-events' `
        $dbName "--result-file=$backupFile"
    if ($LASTEXITCODE -ne 0) {
        throw "Backup failed (exit code $LASTEXITCODE). Nothing was deleted."
    }
    if (-not (Test-Path -LiteralPath $backupFile) -or (Get-Item -LiteralPath $backupFile).Length -le 0) {
        throw 'Backup file is empty. Nothing was deleted.'
    }
    $backupSize = [math]::Round((Get-Item -LiteralPath $backupFile).Length / 1MB, 2)
    Write-Host "Backup OK: $backupFile ($backupSize MB)"
    Write-Host ''

    # ---------- 2. explicit confirmation ----------
    Write-Host 'This will permanently delete:'
    Write-Host '  - all assignments, papers, submissions, answer records'
    Write-Host '  - all chat sessions, microcourses, knowledge-graph tasks'
    Write-Host '  - all AI generation / grading tasks and import tasks'
    Write-Host '  - all security events, audit logs and uploaded files'
    Write-Host '  - every question except the earliest 10 active parent questions'
    Write-Host 'Accounts, classes, knowledge points and model config are kept.'
    if ($Yes) {
        Write-Host 'Confirmed by -Yes, continuing.'
    } else {
        $answer = Read-Host 'Type YES to continue'
        if ($answer -ne 'YES') {
            Write-Host 'Cancelled. Database was not modified.'
            return
        }
    }

    # ---------- 3. run the cleanup SQL ----------
    if (-not (Test-Path -LiteralPath $sqlFile)) {
        throw "SQL file not found: $sqlFile"
    }
    $sql = [System.IO.File]::ReadAllText($sqlFile, [System.Text.Encoding]::UTF8)

    Write-Host ''
    Write-Host 'Running cleanup...'
    & $mysqlExe "--host=$dbHost" "--port=$dbPort" "--user=$dbUser" `
        '--default-character-set=utf8mb4' $dbName '-e' $sql
    if ($LASTEXITCODE -ne 0) {
        throw "Cleanup failed (exit code $LASTEXITCODE). The transaction was rolled back. If this is a DELETE privilege error on audit tables, run the script with a root account."
    }

    # ---------- 4. remove uploaded and parsed files ----------
    foreach ($dirName in @('uploads', 'uploads_at')) {
        $dir = Join-Path $root (Join-Path 'data' $dirName)
        if (Test-Path -LiteralPath $dir) {
            Get-ChildItem -LiteralPath $dir -Force -ErrorAction SilentlyContinue |
                Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
    Write-Host 'Uploaded files cleared.'

    Write-Host ''
    Write-Host 'Done. Backup kept at:'
    Write-Host $backupFile
}
catch {
    Write-Host ''
    Write-Host ("[ERROR] " + $_.Exception.Message)
    $script:exitCode = 1
}
finally {
    Write-Host ''
    Write-Host "Log file: $logFile"
    Stop-Transcript | Out-Null
}

exit $script:exitCode
