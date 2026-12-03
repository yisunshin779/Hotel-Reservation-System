$ErrorActionPreference = 'Stop'
$demoRepo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$demoConfig = Get-Content -LiteralPath (Join-Path $demoRepo '.local\runtime\secrets.json') -Raw | ConvertFrom-Json
$demoJars = @()
foreach ($library in @('org\postgresql\postgresql','org\springframework\security\spring-security-crypto','org\springframework\spring-jcl')) {
    $demoJar = Get-ChildItem (Join-Path (Join-Path $env:USERPROFILE '.m2\repository') $library) -Recurse -Filter '*.jar' |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (!$demoJar) { throw ('Build backend first; missing library: '+$library) }
    $demoJars += $demoJar.FullName
}
$demoPreviousPg = $env:PGPASSWORD
$demoPreviousPassword = $env:HOTEL_LOCAL_DEMO_PASSWORD
try {
    $env:PGPASSWORD = $demoConfig.DatabasePassword
    if (!$env:HOTEL_LOCAL_DEMO_PASSWORD) { $env:HOTEL_LOCAL_DEMO_PASSWORD = 'DemoHotel123' }
    & java -Dfile.encoding=UTF-8 -cp ($demoJars -join [IO.Path]::PathSeparator) (Join-Path $PSScriptRoot 'SeedLocalDemoAccounts.java')
    if ($LASTEXITCODE -ne 0) { throw 'Demo-account setup failed; transaction was rolled back.' }
} finally { $env:PGPASSWORD = $demoPreviousPg; $env:HOTEL_LOCAL_DEMO_PASSWORD = $demoPreviousPassword }
