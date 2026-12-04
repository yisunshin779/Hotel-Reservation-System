param(
    [string]$EnvFile = (Join-Path (Split-Path $PSScriptRoot -Parent) '.env'),
    [switch]$SkipBuild
)
$ErrorActionPreference = 'Stop'
$backend = Split-Path $PSScriptRoot -Parent
if (!(Test-Path -LiteralPath $EnvFile)) {
    throw 'Copy Hotel_Backend/.env.example to Hotel_Backend/.env and fill the database and JWT settings first.'
}
foreach ($line in Get-Content -LiteralPath $EnvFile -Encoding UTF8) {
    $entry = $line.Trim()
    if (!$entry -or $entry.StartsWith('#')) { continue }
    $parts = $entry.Split(@('='), 2)
    if ($parts.Count -ne 2 -or $parts[0].Trim() -notmatch '^[A-Z][A-Z0-9_]*$') {
        throw 'Invalid environment entry. Use one KEY=value per line.'
    }
    $value = $parts[1].Trim()
    if (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'"))) {
        $value = $value.Substring(1, $value.Length - 2)
    }
    [Environment]::SetEnvironmentVariable($parts[0].Trim(), $value, 'Process')
}
foreach ($name in @('HOTEL_DB_URL','HOTEL_DB_USER','HOTEL_DB_PASSWORD','HOTEL_JWT_SECRET')) {
    if (![Environment]::GetEnvironmentVariable($name, 'Process')) { throw "Missing $name in backend environment." }
}
if (![Environment]::GetEnvironmentVariable('HOTEL_DB_URL','Process').StartsWith('jdbc:postgresql://')) {
    throw 'HOTEL_DB_URL must be a PostgreSQL JDBC URL.'
}
if ([Text.Encoding]::UTF8.GetByteCount($env:HOTEL_JWT_SECRET) -lt 32) { throw 'HOTEL_JWT_SECRET must contain at least 32 bytes.' }
Push-Location $backend
try {
    if (!$SkipBuild) {
        & .\mvnw.cmd -B -ntp -DskipTests package
        if ($LASTEXITCODE -ne 0) { throw 'Backend build failed.' }
    }
    $jar = Join-Path $backend 'target\hotel-backend-0.0.1-SNAPSHOT.jar'
    if (!(Test-Path -LiteralPath $jar)) { throw 'Build the backend first.' }
    & java -jar $jar --spring.profiles.active=development --spring.flyway.enabled=true --spring.jpa.hibernate.ddl-auto=none --hotel.booking.canonical-enabled=true --debug=false
    exit $LASTEXITCODE
} finally { Pop-Location }
