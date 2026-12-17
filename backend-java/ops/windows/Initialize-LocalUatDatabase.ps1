param([string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'Initialization scope is C:\HRMIS.'}
$s=Get-Content -LiteralPath (Join-Path $Root 'config/database-secrets.json') -Raw | ConvertFrom-Json
$bin=Join-Path $Root 'runtime/postgres/bin';$data=Join-Path $Root 'data/postgres'
$env:DEBUG='false';$env:TRACE='false'
$env:PGHOST='127.0.0.1';$env:PGPORT='5432';$env:PGDATABASE='postgres';$env:PGUSER=$s.DbaUser
$env:PGPASSFILE=Join-Path $Root 'config/database-tools.pgpass';Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
@"
127.0.0.1:5432:*:$($s.DbaUser):$($s.DbaPassword)
127.0.0.1:5432:*:$($s.ReleaseUser):$($s.ReleasePassword)
127.0.0.1:5432:*:$($s.RuntimeUser):$($s.RuntimePassword)
"@ | Set-Content -LiteralPath $env:PGPASSFILE -Encoding ASCII
if(-not (Test-Path (Join-Path $data 'PG_VERSION'))){
    $pwfile=Join-Path $Root 'config/initdb-password.tmp'
    try {
        $s.DbaPassword | Set-Content -LiteralPath $pwfile -Encoding ASCII
        & (Join-Path $bin 'initdb.exe') -D $data -U $s.DbaUser --encoding=UTF8 --locale=C --auth=scram-sha-256 --pwfile=$pwfile *> (Join-Path $Root 'logs/initdb.log')
        if($LASTEXITCODE -ne 0){throw 'Dedicated UAT initdb failed; inspect protected initdb log.'}
    } finally {if(Test-Path -LiteralPath $pwfile){Remove-Item -LiteralPath $pwfile}}
}
$conf=Join-Path $data 'postgresql.conf'
# Dedicated UAT identities only; no replication or LAN authentication entries.
@'
host all hrmis_uat_dba,hrmis_release,hrmis_runtime 127.0.0.1/32 scram-sha-256
'@ | Set-Content -LiteralPath (Join-Path $data 'pg_hba.conf') -Encoding ASCII
if((Get-Content $conf -Raw) -notmatch 'HRMIS UAT LOOPBACK'){
@'
# HRMIS UAT LOOPBACK
listen_addresses = '127.0.0.1'
port = 5432
password_encryption = 'scram-sha-256'
timezone = 'UTC'
logging_collector = on
log_directory = 'C:/HRMIS/logs'
log_filename = 'postgres-%Y-%m-%d_%H%M%S.log'
log_rotation_age = '1d'
log_rotation_size = '10MB'
log_statement = 'none'
log_min_error_statement = 'panic'
log_error_verbosity = 'terse'
log_parameter_max_length = 0
log_parameter_max_length_on_error = 0
'@ | Add-Content -LiteralPath $conf -Encoding ASCII
}
& (Join-Path $bin 'pg_ctl.exe') status -D $data *> $null
if($LASTEXITCODE -ne 0){
    # Start-Process -Wait also waits for descendant postgres processes on Windows.
    # Wait only for pg_ctl itself, which exits after the server reports readiness.
    $pg=Start-Process -FilePath (Join-Path $bin 'pg_ctl.exe') -ArgumentList @('start','-D',"`"$data`"",'-l',"`"$Root\logs\postgres-startup.log`"") -WindowStyle Hidden -PassThru
    if(-not $pg.WaitForExit(60000)){throw 'Timed out waiting for PostgreSQL startup; inspect before retrying.'}
    if($pg.ExitCode -ne 0){throw 'UAT PostgreSQL did not start.'}
}
function Invoke-PrivateSql([string]$Text){
    $Text | & (Join-Path $bin 'psql.exe') -X --no-password -v ON_ERROR_STOP=1 *> (Join-Path $Root 'logs/database-setup.log')
    if($LASTEXITCODE -ne 0){throw 'UAT database setup failed; inspect protected database-setup log.'}
}
Invoke-PrivateSql @'
SELECT 'CREATE DATABASE hrmis_uat' WHERE NOT EXISTS(SELECT 1 FROM pg_database WHERE datname='hrmis_uat') \gexec
'@
$env:PGDATABASE='hrmis_uat'
$roleCount=& (Join-Path $bin 'psql.exe') -X --no-password -Atc "SELECT count(*) FROM pg_roles WHERE rolname IN ('hrmis_release','hrmis_runtime')"
if($LASTEXITCODE -ne 0){throw 'Cannot inspect dedicated UAT roles.'}
if([int]$roleCount -eq 0){
    & (Join-Path $bin 'psql.exe') -X --no-password -f (Join-Path $Root 'ops/database/provision.sql') *> (Join-Path $Root 'logs/database-provision.log')
    if($LASTEXITCODE -ne 0){throw 'UAT role provisioning failed.'}
    Invoke-PrivateSql "ALTER ROLE hrmis_release PASSWORD '$($s.ReleasePassword)'; ALTER ROLE hrmis_runtime PASSWORD '$($s.RuntimePassword)';"
} elseif([int]$roleCount -ne 2){throw 'Incomplete role provisioning; inspect rather than reset credentials.'}
& (Join-Path $Root 'runtime/java/bin/java.exe') -jar (Join-Path $Root 'app/hrmis.jar') --spring.profiles.active=prod-release --spring.config.additional-location=file:C:/HRMIS/config/release.properties *> (Join-Path $Root 'logs/release.log')
if($LASTEXITCODE -ne 0){throw 'UAT migration/schema validation failed; inspect protected release log.'}
$env:PGUSER=$s.ReleaseUser
& (Join-Path $bin 'psql.exe') -X --no-password -f (Join-Path $Root 'ops/database/runtime-grants.sql') *> (Join-Path $Root 'logs/runtime-grants.log')
if($LASTEXITCODE -ne 0){throw 'UAT runtime grants failed.'}
Write-Output 'Dedicated UAT cluster is loopback-only; V19 migration and separated runtime grants completed.'
