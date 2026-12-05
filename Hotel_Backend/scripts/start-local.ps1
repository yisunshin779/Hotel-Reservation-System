param([switch]$Stop)
$ErrorActionPreference = 'Stop'
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$runtime = Join-Path $repo '.local\runtime'
$pg = Join-Path $runtime 'postgres-tools\bin'
$data = Join-Path $runtime 'pgdata'
$mailpit = Join-Path $runtime 'mailpit\mailpit.exe'
$jar = Join-Path $repo 'Hotel_Backend\target\hotel-backend-0.0.1-SNAPSHOT.jar'

function OwnedProcess([string]$name) {
    $file = Join-Path $runtime ($name + '.process.json')
    if (!(Test-Path -LiteralPath $file)) { return $null }
    $saved = Get-Content -LiteralPath $file -Raw | ConvertFrom-Json
    $process = Get-Process -Id $saved.Id -ErrorAction SilentlyContinue
    if ($process -and $process.StartTime.ToUniversalTime().ToString('o') -eq $saved.Started) { return $process }
    return $null
}
function SaveProcess([string]$name, $process) {
    @{ Id=$process.Id; Started=$process.StartTime.ToUniversalTime().ToString('o') } |
        ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtime ($name + '.process.json')) -Encoding UTF8
}
function RequirePort([int]$port) {
    if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) {
        throw "Port $port is already used by another process. No existing process was stopped."
    }
}
if ($Stop) {
    foreach ($name in @('backend','mailpit')) {
        $process = OwnedProcess $name
        if ($process) { Stop-Process -Id $process.Id; Write-Host "Stopped $name" }
    }
    if (Test-Path -LiteralPath (Join-Path $data 'postmaster.pid')) {
        & (Join-Path $pg 'pg_ctl.exe') stop -D $data -m fast -w
        if ($LASTEXITCODE -ne 0) { throw 'Could not stop local PostgreSQL' }
    }
    Write-Host 'Local data is preserved.'
    exit 0
}
foreach ($file in @((Join-Path $pg 'initdb.exe'), $mailpit, $jar)) {
    if (!(Test-Path -LiteralPath $file)) { throw "Missing local prerequisite: $file. See README local setup." }
}
New-Item -ItemType Directory -Path $runtime -Force | Out-Null
$configPath = Join-Path $runtime 'secrets.json'
if (!(Test-Path -LiteralPath $configPath)) {
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    $dbBytes = New-Object byte[] 32
    $jwtBytes = New-Object byte[] 48
    $rng.GetBytes($dbBytes); $rng.GetBytes($jwtBytes); $rng.Dispose()
    @{ DatabasePassword=[Convert]::ToBase64String($dbBytes); JwtSecret=[Convert]::ToBase64String($jwtBytes) } |
        ConvertTo-Json | Set-Content -LiteralPath $configPath -Encoding UTF8
}
$config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
$localDatabase = if ($config.PSObject.Properties.Name -contains 'DatabaseName') { [string]$config.DatabaseName } else { 'su_hotel_local' }
if ($localDatabase -notmatch '^su_hotel_[a-z0-9_]+$') { throw 'Invalid local DatabaseName in runtime configuration.' }
if (!(Test-Path -LiteralPath (Join-Path $data 'PG_VERSION'))) {
    if (Test-Path -LiteralPath $data) { throw 'An incomplete data directory exists; inspect it before retrying.' }
    $passwordFile = Join-Path $runtime 'pg-init-password.txt'
    [IO.File]::WriteAllText($passwordFile, $config.DatabasePassword)
    try {
        & (Join-Path $pg 'initdb.exe') -D $data -U hotel_admin --encoding=UTF8 --locale=C --auth-host=scram-sha-256 --auth-local=scram-sha-256 "--pwfile=$passwordFile"
        if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL initialization failed' }
    } finally { Remove-Item -LiteralPath $passwordFile -ErrorAction SilentlyContinue }
}
& (Join-Path $pg 'pg_ctl.exe') status -D $data 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) {
    RequirePort 5433
    & (Join-Path $pg 'pg_ctl.exe') start -D $data -l (Join-Path $runtime 'postgres.log') -o '-h 127.0.0.1 -p 5433' -w
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL startup failed; inspect .local/runtime/postgres.log' }
}
$previousPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $config.DatabasePassword
    $driver = Get-ChildItem (Join-Path $env:USERPROFILE '.m2\repository\org\postgresql\postgresql') -Recurse -Filter 'postgresql-*.jar' | Where-Object { $_.Name -notmatch 'sources|javadoc' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (!$driver) { throw 'Build backend with Maven first to download the JDBC driver.' }
    & java -cp $driver.FullName (Join-Path $PSScriptRoot 'EnsureLocalDatabase.java') $localDatabase
    if ($LASTEXITCODE -ne 0) { throw 'Could not prepare the local database' }
} finally { $env:PGPASSWORD = $previousPassword }

if (!(OwnedProcess 'mailpit')) {
    RequirePort 8025; RequirePort 1025
    $process = Start-Process -FilePath $mailpit -ArgumentList @('--listen','127.0.0.1:8025','--smtp','127.0.0.1:1025','--database', ('"' + (Join-Path $runtime 'mailpit.db') + '"')) -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtime 'mailpit.log') -RedirectStandardError (Join-Path $runtime 'mailpit-error.log')
    SaveProcess 'mailpit' $process
}
if (!(OwnedProcess 'backend')) {
    RequirePort 8080
    $env:HOTEL_DB_URL = "jdbc:postgresql://127.0.0.1:5433/$localDatabase"
    $env:HOTEL_DB_USER = 'hotel_admin'
    $env:HOTEL_DB_PASSWORD = $config.DatabasePassword
    $env:HOTEL_JWT_SECRET = $config.JwtSecret
    $env:HOTEL_FLYWAY_ENABLED = 'true'
    $env:HOTEL_DDL_AUTO = 'none'
    $env:HOTEL_DEV_SEED_ENABLED = 'true'
    $env:HOTEL_CANONICAL_BOOKING_ENABLED = 'true'
    $env:HOTEL_BASIC_AUTH_ENABLED = 'false'
    $env:HOTEL_SCHEMA_MODE = 'operational'
    $env:HOTEL_PUBLIC_BASE_URL = 'http://localhost:8080'
    $env:HOTEL_FRONTEND_BASE_URL = 'http://localhost:5173'
    $env:HOTEL_SMTP_HOST = '127.0.0.1'
    $env:HOTEL_SMTP_PORT = '1025'
    $env:HOTEL_SMTP_USER = 'local@su-hotel.test'
    $env:HOTEL_SMTP_PASSWORD = ''
    $env:HOTEL_NOTIFICATIONS_ENABLED = 'true'
    $env:HOTEL_NOTIFICATIONS_DELAY_MS = '2000'
    $java = (Get-Command java -ErrorAction Stop).Source
    $process = Start-Process -FilePath $java -ArgumentList @('-jar', ('"' + $jar + '"'), '--spring.profiles.active=development','--debug=false','--server.address=127.0.0.1','--server.port=8080','--spring.mail.properties.mail.smtp.auth=false','--spring.mail.properties.mail.smtp.starttls.enable=false') -WorkingDirectory (Join-Path $repo 'Hotel_Backend') -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtime 'backend.log') -RedirectStandardError (Join-Path $runtime 'backend-error.log')
    SaveProcess 'backend' $process
}
$deadline = (Get-Date).AddSeconds(90)
$ready = $false
while ((Get-Date) -lt $deadline) {
    $backend = OwnedProcess 'backend'
    if (!$backend) { throw 'Backend exited. Inspect .local/runtime/backend.log and backend-error.log.' }
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri 'http://127.0.0.1:8080/api/v1/auth/registration-options' -TimeoutSec 3
        if ($response.StatusCode -eq 200) { $ready = $true; break }
    } catch { }
    Start-Sleep -Seconds 1
}
if (!$ready) { throw 'Backend did not become ready. Inspect .local/runtime/backend.log before retrying.' }
Write-Host 'Backend ready: http://localhost:8080'
Write-Host 'Local email inbox: http://localhost:8025 (messages stay on this machine)'
Write-Host 'Logs and persistent local data: .local/runtime'
exit 0
