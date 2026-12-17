param([string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'Scope is the dedicated C:\HRMIS UAT installation.'}
$manifest=Get-Content (Join-Path $Root 'deployment.json') -Raw | ConvertFrom-Json
if($manifest.purpose -ne 'LOCAL_UAT_NOT_OFFICIAL' -or $manifest.database -ne 'hrmis_uat'){throw 'Not the approved fictional-data UAT installation.'}
$env:PGHOST='127.0.0.1';$env:PGPORT='5432';$env:PGDATABASE='hrmis_uat';$env:PGUSER='hrmis_runtime';$env:PGPASSFILE=Join-Path $Root 'config/database-tools.pgpass'
Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
$count=& (Join-Path $Root 'runtime/postgres/bin/psql.exe') -X --no-password -Atc 'SELECT count(*) FROM hrmis.user_accounts'
if($LASTEXITCODE -ne 0){throw 'Cannot inspect UAT account state.'}
if([int]$count -ne 0){throw 'Accounts already exist. No reset or re-bootstrap is performed.'}
$file=Join-Path $Root 'config/uat-accounts.json'
if(Test-Path -LiteralPath $file){throw 'Existing protected tester material must be inspected before bootstrap.'}
$bytes=New-Object byte[] 32;$random=[Security.Cryptography.RandomNumberGenerator]::Create()
try{$random.GetBytes($bytes)}finally{$random.Dispose()}
$password=([BitConverter]::ToString($bytes)).Replace('-','').ToLowerInvariant()+'aA9!'
@{admin=@{username='uat.admin';password=$password}} | ConvertTo-Json | Set-Content -LiteralPath $file -Encoding UTF8
$temporary=Join-Path $Root 'config/bootstrap-once.properties'
try {
    @("HRMIS_BOOTSTRAP_USERNAME=uat.admin","HRMIS_BOOTSTRAP_PASSWORD=$password") | Set-Content -LiteralPath $temporary -Encoding ASCII
    $env:DEBUG='false';$env:TRACE='false'
    & (Join-Path $Root 'runtime/java/bin/java.exe') -jar (Join-Path $Root 'app/hrmis.jar') --spring.profiles.active=bootstrap-admin --spring.main.web-application-type=none --spring.config.additional-location=file:C:/HRMIS/config/runtime.properties,file:C:/HRMIS/config/bootstrap-once.properties --logging.level.root=INFO --logging.level.org.springframework=INFO --logging.level.org.hibernate=WARN *> (Join-Path $Root 'logs/bootstrap.log')
    if($LASTEXITCODE -ne 0){throw 'UAT bootstrap failed; inspect protected log and account state before retrying.'}
} finally {if(Test-Path -LiteralPath $temporary){Remove-Item -LiteralPath $temporary};$password=$null}
Write-Output 'Fictional UAT administrator created. Credentials remain in the protected config directory; no password was printed.'
