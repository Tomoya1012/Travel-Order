param([string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'Dedicated fictional UAT installation only.'}
$meta=Get-Content "$Root/deployment.json" -Raw | ConvertFrom-Json
if($meta.purpose -ne 'LOCAL_UAT_NOT_OFFICIAL'){throw 'Fictional UAT marker required.'}
if(Get-Service HRMIS-UAT-App -ErrorAction SilentlyContinue){throw 'This rehearsal is for temporary-process mode only; use controlled service backup/restore procedures after service installation.'}
if(-not (Test-Path "$Root/data/temporary-processes.json")){throw 'Expected temporary UAT processes are absent.'}
$bin="$Root/runtime/postgres/bin"
$env:PGHOST='127.0.0.1';$env:PGPORT='5432';$env:PGDATABASE='hrmis_uat';$env:PGUSER='hrmis_runtime'
$env:PGPASSFILE="$Root/config/database-tools.pgpass"
Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
foreach($statement in @('ALTER TABLE hrmis.leave_transactions DISABLE TRIGGER ALL','DROP TABLE hrmis.leave_transactions CASCADE')){
    try {
        $ErrorActionPreference='Continue' # Expected PostgreSQL denial is native stderr on Windows PowerShell.
        $result="BEGIN; $statement; ROLLBACK;" | & "$bin/psql.exe" -X --no-password -v VERBOSITY=sqlstate 2>&1
    } finally {$ErrorActionPreference='Stop'}
    if(($result -join "`n") -notmatch '42501'){throw 'Runtime DDL denial was not demonstrated.'}
}
Write-Output 'PASS: runtime ALTER and DROP denied with SQLSTATE 42501; probes rolled back.'
$p=Get-Content "$Root/data/temporary-processes.json" -Raw | ConvertFrom-Json
foreach($processId in @($p.app,$p.proxy)){
    $owned=Get-Process -Id $processId -ErrorAction SilentlyContinue
    if($owned){if(-not $owned.Path.StartsWith('C:\HRMIS\runtime\',[StringComparison]::OrdinalIgnoreCase)){throw 'Unexpected process identity.'};Stop-Process -Id $processId}
}
Remove-Item -LiteralPath "$Root/data/temporary-processes.json"
$restored=$null
try {
    $env:PGUSER='hrmis_release'
    & "$Root/ops/Backup.ps1" -PgBin $bin -Destination "$Root/backup" -RetentionDays 7 -WritesStopped
    $manifest=Get-ChildItem "$Root/backup/hrmis_*.json" | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
    $replacement='hrmis_uat_restore_'+[DateTime]::UtcNow.ToString('yyyyMMddHHmmss')
    $env:PGUSER='hrmis_uat_dba';$env:PGDATABASE='postgres'
    & "$bin/psql.exe" -X --no-password -v ON_ERROR_STOP=1 -c "CREATE DATABASE $replacement"
    if($LASTEXITCODE -ne 0){throw 'Replacement creation failed.'}
    $env:PGDATABASE=$replacement
    & "$bin/psql.exe" -X --no-password -v ON_ERROR_STOP=1 -c "REVOKE ALL ON DATABASE $replacement FROM PUBLIC; REVOKE CREATE ON SCHEMA public FROM PUBLIC; GRANT CONNECT ON DATABASE $replacement TO hrmis_release,hrmis_runtime; GRANT CREATE ON DATABASE $replacement TO hrmis_release;"
    if($LASTEXITCODE -ne 0){throw 'Replacement grants failed.'}
    $env:PGUSER='hrmis_release'
    & "$Root/ops/Restore.ps1" -PgBin $bin -Manifest $manifest.FullName -ReplacementDatabase $replacement
    & "$bin/psql.exe" -X --no-password -v ON_ERROR_STOP=1 -f "$Root/ops/database/runtime-grants.sql" > "$Root/logs/restore-grants.log"
    if($LASTEXITCODE -ne 0){throw 'Restored runtime grants failed.'}
    $env:PGUSER='hrmis_uat_dba'
    & "$bin/psql.exe" -X --no-password -v ON_ERROR_STOP=1 -c "REVOKE CREATE ON DATABASE $replacement FROM hrmis_release"
    if($LASTEXITCODE -ne 0){throw 'Temporary CREATE revoke failed.'}
    $config=(Get-Content "$Root/config/runtime.properties" -Raw).Replace('5432/hrmis_uat',"5432/$replacement")
    $config | Set-Content "$Root/config/restore-runtime.properties" -Encoding ASCII
    $env:DEBUG='false';$env:TRACE='false'
    $restored=Start-Process "$Root/runtime/java/bin/java.exe" -ArgumentList @('-jar',"$Root/app/hrmis.jar",'--spring.profiles.active=prod','--spring.config.additional-location=file:C:/HRMIS/config/restore-runtime.properties','--server.port=8081','--logging.file.name=C:/HRMIS/logs/restored-app.log') -WorkingDirectory $Root -WindowStyle Hidden -PassThru -RedirectStandardOutput "$Root/logs/restored-console.log" -RedirectStandardError "$Root/logs/restored-error.log"
    $ready=$false
    for($attempt=0;$attempt -lt 45;$attempt++){
        if($restored.HasExited){throw 'Restored application exited; inspect protected logs.'}
        try { $response=Invoke-RestMethod 'http://127.0.0.1:8081/actuator/health/readiness'; if($response.status -eq 'UP'){$ready=$true;break} } catch {}
        Start-Sleep -Seconds 1
    }
    if(-not $ready){throw 'Restored application readiness failed.'}
    @{replacementDatabase=$replacement;backupManifest=$manifest.Name;verifiedUtc=[DateTime]::UtcNow.ToString('o');fingerprintsMatch=$true;restoredApplicationReady=$true} | ConvertTo-Json | Set-Content "$Root/backup/restore-evidence.json"
    Write-Output "PASS: all restored database/evidence fingerprints match; installed JAR ready on replacement database $replacement."
} finally {
    if($restored -and -not $restored.HasExited){Stop-Process -Id $restored.Id}
    if(Test-Path "$Root/config/restore-runtime.properties"){Remove-Item -LiteralPath "$Root/config/restore-runtime.properties"}
    & "$Root/ops/windows/Start-UatProcesses.ps1" -Root $Root
}
