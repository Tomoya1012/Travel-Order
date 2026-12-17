param([Parameter(Mandatory)][string]$Jar,[Parameter(Mandatory)][string]$JavaHome,
 [Parameter(Mandatory)][string]$PostgresHome,[Parameter(Mandatory)][string]$Caddy,
 [Parameter(Mandatory)][string]$WinSW,[string]$Destination)
$ErrorActionPreference='Stop'
$repository=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
if(-not $Destination){$Destination=Join-Path $repository ('dist/HRMIS-development-'+[DateTime]::UtcNow.ToString('yyyyMMddHHmmss'))}
if(Test-Path $Destination){throw 'Use a new package directory; existing artifacts are never overwritten.'}
$Jar=(Resolve-Path $Jar).Path;$JavaHome=(Resolve-Path $JavaHome).Path;$PostgresHome=(Resolve-Path $PostgresHome).Path
foreach($file in @($Jar,(Join-Path $JavaHome 'bin/java.exe'),(Join-Path $PostgresHome 'bin/pg_ctl.exe'),$Caddy,$WinSW)){if(-not(Test-Path $file -PathType Leaf)){throw 'Missing runtime input.'}}
$javaRelease=Get-Content (Join-Path $JavaHome 'release') -Raw
if($javaRelease -notmatch '(?m)^JAVA_VERSION="(21\.[^"]+)"'){throw 'Java 21 is required.'};$javaVersion=$Matches[1]
New-Item -ItemType Directory (Join-Path $Destination 'payload/app'),(Join-Path $Destination 'payload/runtime') -Force|Out-Null
Copy-Item $Jar (Join-Path $Destination 'payload/app/hrmis.jar')
# Only immutable runtime binaries/libraries; never copy data, logs, configs, ACME or an existing database.
Copy-Item $JavaHome (Join-Path $Destination 'payload/runtime/java') -Recurse
foreach($dir in @('bin','lib','share')){New-Item -ItemType Directory (Join-Path $Destination 'payload/runtime/postgres') -Force|Out-Null;Copy-Item (Join-Path $PostgresHome $dir) (Join-Path $Destination "payload/runtime/postgres/$dir") -Recurse}
New-Item -ItemType Directory (Join-Path $Destination 'payload/runtime/caddy')|Out-Null
Copy-Item $Caddy (Join-Path $Destination 'payload/runtime/caddy/caddy.exe')
Copy-Item $WinSW (Join-Path $Destination 'payload/runtime/WinSW.exe')
Copy-Item (Join-Path $repository 'ops/database') (Join-Path $Destination 'payload/database') -Recurse
foreach($file in @('Manager.ps1','Manager.Worker.ps1','Manager.Core.ps1','Setup.ps1','README-FIRST.txt','README-CLIENTS.txt')){Copy-Item (Join-Path $PSScriptRoot $file) $Destination}
foreach($file in @('Monitor.Core.ps1','activity.sql','privilege.sql')){Copy-Item (Join-Path $repository "ops/monitor/$file") $Destination}
$compiler=Join-Path $env:WINDIR 'Microsoft.NET/Framework64/v4.0.30319/csc.exe'
& $compiler /nologo /target:winexe ("/out:"+(Join-Path $Destination 'HRMIS-Server-Manager.exe')) /reference:System.Windows.Forms.dll (Join-Path $PSScriptRoot 'Launcher.cs')
if($LASTEXITCODE){throw 'Launcher compilation failed.'}
$commit=& git -C $repository rev-parse HEAD
$dirty=@(& git -C $repository status --porcelain).Count -gt 0
$payload=[IO.Path]::GetFullPath((Join-Path $Destination 'payload'))
$files=@(Get-ChildItem $payload -Recurse -File | Sort-Object FullName | ForEach-Object {@{path=$_.FullName.Substring($payload.Length+1);sha256=(Get-FileHash $_.FullName).Hash}})
@{format=1;purpose='DEVELOPMENT_CANDIDATE_NOT_MANAGEMENT_READY';installerVerified=$false;commit=$commit;dirty=$dirty;schemaVersion=20;java=$javaVersion;createdUtc=[DateTime]::UtcNow.ToString('o');files=$files}|ConvertTo-Json -Depth 5|Set-Content (Join-Path $Destination 'release-manifest.json') -Encoding UTF8
Write-Output "Development package: $Destination. Installer acceptance and demo routing are not yet certified."
