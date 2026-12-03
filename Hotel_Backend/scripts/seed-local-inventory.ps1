$ErrorActionPreference = 'Stop'
$inventoryRepo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$inventorySecretsPath = Join-Path $inventoryRepo '.local\runtime\secrets.json'
if (!(Test-Path -LiteralPath $inventorySecretsPath)) {
    throw 'Run Hotel_Backend/scripts/start-local.ps1 first.'
}
$inventoryConfig = Get-Content -LiteralPath $inventorySecretsPath -Raw | ConvertFrom-Json
$inventoryDriver = Get-ChildItem (Join-Path $env:USERPROFILE '.m2\repository\org\postgresql\postgresql') -Recurse -Filter 'postgresql-*.jar' |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (!$inventoryDriver) { throw 'Build the backend first to download the PostgreSQL JDBC driver.' }
$inventoryPreviousPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $inventoryConfig.DatabasePassword
    & java -cp $inventoryDriver.FullName (Join-Path $PSScriptRoot 'SeedLocalInventory.java') (Join-Path $inventoryRepo 'Hotel_Database\sql\03_seed.sql')
    if ($LASTEXITCODE -ne 0) { throw 'Local sample inventory setup failed. No partial inventory was committed.' }
} finally { $env:PGPASSWORD = $inventoryPreviousPassword }
