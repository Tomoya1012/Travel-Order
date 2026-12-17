param([Parameter(Mandatory)][string]$PgBin,[Parameter(Mandatory)][string]$Destination,
      [Parameter(Mandatory)][ValidateRange(1,3650)][int]$RetentionDays,
      [Parameter(Mandatory)][switch]$WritesStopped)
. (Join-Path $PSScriptRoot Common.ps1)
Assert-PgEnvironment
if(-not $WritesStopped){throw 'Stop application writes before backup and fingerprint capture.'}
if(-not (Test-Path -LiteralPath $Destination -PathType Container)){throw 'Pre-create a protected backup destination outside the database failure domain.'}
$folder=(Resolve-Path -LiteralPath $Destination).Path
$prefix='hrmis_'+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')+'_'+[Guid]::NewGuid().ToString('N')
$archive=Join-Path $folder ($prefix+'.dump')
$checks=Join-Path $folder ($prefix+'.checks')
$partial=$archive+'.partial'
try {
    & (Get-PgTool $PgBin psql) -X --no-password --no-align --tuples-only --file (Join-Path $PSScriptRoot database/verify.sql) > $checks
    Assert-NativeSuccess 'Pre-backup integrity verification'
    & (Get-PgTool $PgBin pg_dump) --no-password --format=custom --file $partial
    Assert-NativeSuccess 'PostgreSQL backup'
    & (Get-PgTool $PgBin pg_restore) --list $partial > $null
    Assert-NativeSuccess 'Backup archive validation'
    Move-Item -LiteralPath $partial -Destination $archive
    $manifest=[ordered]@{format=1;createdUtc=[DateTime]::UtcNow.ToString('o');sourceDatabase=$env:PGDATABASE;archive=[IO.Path]::GetFileName($archive);sha256=(Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash;checks=[IO.Path]::GetFileName($checks);checksSha256=(Get-FileHash -LiteralPath $checks -Algorithm SHA256).Hash;retentionDays=$RetentionDays}
    $manifest | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $folder ($prefix+'.json')) -Encoding UTF8
    # Only this tool's completed backup sets; never recursively delete directories.
    $sets=@(Get-ChildItem -LiteralPath $folder -Filter 'hrmis_*.json' -File | Sort-Object LastWriteTimeUtc -Descending)
    foreach($old in ($sets | Select-Object -Skip 2)) {
        if($old.LastWriteTimeUtc -lt [DateTime]::UtcNow.AddDays(-$RetentionDays)) {
            foreach($extension in @('.dump','.checks','.json')) {
                $target=Join-Path $folder ($old.BaseName+$extension)
                if([IO.Path]::GetDirectoryName([IO.Path]::GetFullPath($target)) -ne $folder){throw 'Retention path escaped destination.'}
                if(Test-Path -LiteralPath $target){Remove-Item -LiteralPath $target}
            }
        }
    }
    Write-Output ('Backup complete: '+[IO.Path]::GetFileName($archive))
} catch {
    if(Test-Path -LiteralPath $partial){Remove-Item -LiteralPath $partial}
    throw
}
