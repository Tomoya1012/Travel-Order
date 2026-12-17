param([Parameter(Mandatory)][string]$PgBin,[Parameter(Mandatory)][string]$Manifest,
      [Parameter(Mandatory)][string]$ReplacementDatabase)
. (Join-Path $PSScriptRoot Common.ps1)
Assert-PgEnvironment
$meta=Get-Content -LiteralPath $Manifest -Raw | ConvertFrom-Json
if($env:PGDATABASE -ne $ReplacementDatabase -or $ReplacementDatabase -eq $meta.sourceDatabase){throw 'Restore requires a distinct, explicitly named replacement database.'}
$folder=Split-Path -Parent (Resolve-Path -LiteralPath $Manifest).Path
foreach($name in @($meta.archive,$meta.checks)){if([IO.Path]::GetFileName($name) -ne $name){throw 'Invalid backup manifest path.'}}
$archive=Join-Path $folder $meta.archive;$checks=Join-Path $folder $meta.checks
if((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $meta.sha256 -or (Get-FileHash -LiteralPath $checks -Algorithm SHA256).Hash -ne $meta.checksSha256){throw 'Backup checksum mismatch.'}
$tables=& (Get-PgTool $PgBin psql) -X --no-password -Atc "SELECT count(*) FROM information_schema.tables WHERE table_schema NOT IN ('pg_catalog','information_schema')"
Assert-NativeSuccess 'Replacement database check'
if([int]$tables -ne 0){throw 'Replacement database is not empty. Restore never cleans an existing database.'}
& (Get-PgTool $PgBin pg_restore) --no-password --dbname $ReplacementDatabase --no-owner --no-acl --exit-on-error --single-transaction $archive
Assert-NativeSuccess 'Restore'
$actual=[IO.Path]::GetTempFileName()
try {
    & (Get-PgTool $PgBin psql) -X --no-password --no-align --tuples-only --file (Join-Path $PSScriptRoot database/verify.sql) > $actual
    Assert-NativeSuccess 'Restored integrity verification'
    if(Compare-Object (Get-Content -LiteralPath $checks) (Get-Content -LiteralPath $actual)){throw 'Restored counts/evidence fingerprints differ. Keep writes stopped.'}
} finally {Remove-Item -LiteralPath $actual}
Write-Output 'Restore verified. Reapply runtime grants, revoke temporary CREATE, start the matching JAR and run readiness/smoke checks before admitting writes.'
