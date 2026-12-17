param([ValidateSet('Runtime','Release')][string]$Mode='Runtime',[Parameter(Mandatory)][string]$Jar)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if(-not (Test-Path -LiteralPath $Jar -PathType Leaf)){throw 'Executable JAR missing.'}
$required=@('DB_URL','HRMIS_DB_SCHEMA')
$required+=if($Mode -eq 'Runtime'){@('DB_USERNAME','DB_PASSWORD')}else{@('MIGRATION_DB_USERNAME','MIGRATION_DB_PASSWORD')}
foreach($name in $required){if([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name))){throw "Missing external setting: $name"}}
foreach($name in @('HRMIS_BOOTSTRAP_PASSWORD','HRMIS_BOOTSTRAP_USERNAME','HRMIS_EMERGENCY_ENABLED','HRMIS_EMERGENCY_SECRET_FILE','HRMIS_EMERGENCY_SECRET_SHA256','HRMIS_EMERGENCY_TEMPORARY_PASSWORD')){if([Environment]::GetEnvironmentVariable($name)){throw 'Remove maintenance secrets before normal deployment.'}}
if($Mode -eq 'Runtime' -and ($env:MIGRATION_DB_PASSWORD -or $env:MIGRATION_DB_USERNAME)){throw 'Runtime environment must not contain release credentials.'}
if($env:HRMIS_DB_SCHEMA -ne 'hrmis'){throw 'Provisioning/restore scripts currently require the dedicated hrmis schema.'}
Write-Output ('JAR SHA256: '+(Get-FileHash -LiteralPath $Jar -Algorithm SHA256).Hash)
Write-Output 'Environment presence preflight passed. Application startup performs authoritative effective-configuration and runtime-role checks.'
