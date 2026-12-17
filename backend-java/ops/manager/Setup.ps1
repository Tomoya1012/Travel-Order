param([string]$Root=(Join-Path $env:ProgramData 'HRMIS'))
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Manager.Core.ps1"
if(-not [Environment]::Is64BitOperatingSystem -or [Environment]::OSVersion.Version.Major -lt 10){throw 'Windows 10/11 x64 is required.'}
if(-not ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)){throw 'Administrator permission is required.'}
$Root=[IO.Path]::GetFullPath($Root)
if($Root -ne [IO.Path]::GetFullPath((Join-Path $env:ProgramData 'HRMIS'))){throw 'This installer uses the standard protected HRMIS data directory.'}
if(Test-Path $Root){throw 'HRMIS directory already exists. Preserve it; use the installed manager or ask IT to inspect incomplete setup.'}
foreach($name in @('HRMIS-UAT-Postgres','HRMIS-UAT-App','HRMIS-UAT-Proxy')){if(Get-Service $name -ErrorAction SilentlyContinue){throw 'An HRMIS installation already exists. This setup will not overwrite it.'}}
if(@(Get-NetTCPConnection -State Listen | Where-Object {$_.LocalPort -in 443,5432,8080}).Count){throw 'A required port is occupied. No existing installation was changed.'}
$disk=Get-PSDrive -Name ([IO.Path]::GetPathRoot($Root).Substring(0,1))
if($disk.Free -lt 5GB){throw 'At least 5 GB free disk space is required.'}
$net=@(Select-HrmisNetworks @(Get-NetAdapter) @(Get-NetIPAddress -AddressFamily IPv4))
if($net.Count -ne 1){throw 'Connect one physical office LAN interface for setup. Multiple networks require IT selection before setup.'}
$network=$net[0]
$profile=Get-NetConnectionProfile -InterfaceIndex $network.InterfaceIndex
$profileName=if($profile.NetworkCategory -eq 'DomainAuthenticated'){'Domain'}else{[string]$profile.NetworkCategory}
$payload=Join-Path $PSScriptRoot 'payload'
$release=Get-Content (Join-Path $PSScriptRoot 'release-manifest.json') -Raw | ConvertFrom-Json
if(-not $release.PSObject.Properties['installerVerified'] -or -not $release.installerVerified){throw 'This development package has not passed isolated installation acceptance. Do not use it for a management demonstration.'}
foreach($file in $release.files){
    $path=[IO.Path]::GetFullPath((Join-Path $payload $file.path))
    if(-not $path.StartsWith([IO.Path]::GetFullPath($payload)+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Invalid package path.'}
    if((Get-FileHash $path -Algorithm SHA256).Hash -ne $file.sha256){throw 'Package integrity check failed. Request a fresh package.'}
}
foreach($required in @('app/hrmis.jar','runtime/java/bin/java.exe','runtime/postgres/bin/initdb.exe','runtime/caddy/caddy.exe','runtime/WinSW.exe')){if(-not(Test-Path (Join-Path $payload $required))){throw 'Package is incomplete.'}}
# New directory only. A failed setup is preserved for diagnosis, never deleted or reinitialized.
New-Item -ItemType Directory $Root | Out-Null
& icacls.exe $Root /inheritance:r /grant:r '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' | Out-Null
if($LASTEXITCODE){throw 'Cannot protect installation directory.'}
foreach($folder in @('app','runtime','config','data','logs','backup','public','services','manager')){New-Item -ItemType Directory (Join-Path $Root $folder) | Out-Null}
Copy-Item (Join-Path $payload 'app/*') (Join-Path $Root 'app') -Recurse
Copy-Item (Join-Path $payload 'runtime/*') (Join-Path $Root 'runtime') -Recurse
Get-ChildItem $PSScriptRoot -File | Copy-Item -Destination (Join-Path $Root 'manager')
Copy-Item (Join-Path $payload 'database') (Join-Path $Root 'manager/database') -Recurse
function Secret { $bytes=New-Object byte[] 32;$random=[Security.Cryptography.RandomNumberGenerator]::Create();try{$random.GetBytes($bytes);return ([BitConverter]::ToString($bytes)).Replace('-','').ToLowerInvariant()}finally{$random.Dispose()} }
$secrets=@{DbaUser='hrmis_uat_dba';DbaPassword=(Secret);ReleaseUser='hrmis_release';ReleasePassword=(Secret);RuntimeUser='hrmis_runtime';RuntimePassword=(Secret)}
$secrets|ConvertTo-Json|Set-Content (Join-Path $Root 'config/database-secrets.json') -Encoding UTF8
$unix=$Root.Replace('\','/')
@("DB_URL=jdbc:postgresql://127.0.0.1:5432/hrmis_uat","DB_USERNAME=hrmis_runtime","DB_PASSWORD=$($secrets.RuntimePassword)",'HRMIS_DB_SCHEMA=hrmis','spring.datasource.hikari.schema=hrmis','spring.jpa.properties.hibernate.default_schema=hrmis','spring.flyway.enabled=false',"logging.file.name=$unix/logs/application.log",'logging.logback.rollingpolicy.max-file-size=10MB','logging.logback.rollingpolicy.max-history=7')|Set-Content (Join-Path $Root 'config/runtime.properties') -Encoding ASCII
@('DB_URL=jdbc:postgresql://127.0.0.1:5432/hrmis_uat','MIGRATION_DB_USERNAME=hrmis_release',"MIGRATION_DB_PASSWORD=$($secrets.ReleasePassword)",'HRMIS_DB_SCHEMA=hrmis')|Set-Content (Join-Path $Root 'config/release.properties') -Encoding ASCII
$pass=Join-Path $Root 'config/database-tools.pgpass'
@("127.0.0.1:5432:*:hrmis_uat_dba:$($secrets.DbaPassword)","127.0.0.1:5432:*:hrmis_release:$($secrets.ReleasePassword)","127.0.0.1:5432:*:hrmis_runtime:$($secrets.RuntimePassword)")|Set-Content $pass -Encoding ASCII
$bin=Join-Path $Root 'runtime/postgres/bin';$data=Join-Path $Root 'data/postgres'
function Native([string]$exe,[string[]]$arguments,[string]$log){
    $p=Start-Process $exe -ArgumentList $arguments -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $Root "logs/$log.log") -RedirectStandardError (Join-Path $Root "logs/$log-error.log")
    if(-not $p.WaitForExit(120000)){throw 'Setup operation timed out. Installation preserved for IT inspection.'}
    if($p.ExitCode -ne 0){throw 'Setup operation failed. Inspect protected installation logs.'}
}
$pw=Join-Path $Root 'config/initdb-password.tmp'
try{$secrets.DbaPassword|Set-Content $pw -Encoding ASCII;Native "$bin/initdb.exe" @('-D',"`"$data`"",'-U','hrmis_uat_dba','--encoding=UTF8','--locale=C','--auth=scram-sha-256',"--pwfile=`"$pw`"") 'initdb'}finally{if(Test-Path $pw){Remove-Item -LiteralPath $pw}}
@("listen_addresses='127.0.0.1'",'port=5432',"timezone='UTC'","password_encryption='scram-sha-256'","log_statement='none'","log_min_error_statement='panic'","log_error_verbosity='terse'",'log_parameter_max_length=0','log_parameter_max_length_on_error=0')|Add-Content (Join-Path $data 'postgresql.conf') -Encoding ASCII
'host all hrmis_uat_dba,hrmis_release,hrmis_runtime 127.0.0.1/32 scram-sha-256'|Set-Content (Join-Path $data 'pg_hba.conf') -Encoding ASCII
Native "$bin/pg_ctl.exe" @('start','-D',"`"$data`"",'-l',"`"$Root/logs/postgres.log`"",'-w') 'postgres-start'
$env:PGHOST='127.0.0.1';$env:PGPORT='5432';$env:PGDATABASE='postgres';$env:PGUSER='hrmis_uat_dba';$env:PGPASSFILE=$pass
Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
function Sql([string]$sql){$sql| & "$bin/psql.exe" -X -w -v ON_ERROR_STOP=1 *> (Join-Path $Root 'logs/setup-sql.log');if($LASTEXITCODE){throw 'Database setup failed. Installation preserved.'}}
Sql 'CREATE DATABASE hrmis_uat;'
$env:PGDATABASE='hrmis_uat'
Sql ([IO.File]::ReadAllText((Join-Path $Root 'manager/database/provision.sql')))
Sql "ALTER ROLE hrmis_release PASSWORD '$($secrets.ReleasePassword)'; ALTER ROLE hrmis_runtime PASSWORD '$($secrets.RuntimePassword)';"
$java=Join-Path $Root 'runtime/java/bin/java.exe';$jar=Join-Path $Root 'app/hrmis.jar'
$env:DEBUG='false';$env:TRACE='false'
$releaseUri=([uri](Join-Path $Root 'config/release.properties')).AbsoluteUri
Native $java @('-jar',"`"$jar`"",'--spring.profiles.active=prod-release',"--spring.config.additional-location=$releaseUri") 'release'
$env:PGUSER='hrmis_release';Sql ([IO.File]::ReadAllText((Join-Path $Root 'manager/database/runtime-grants.sql')))
Remove-Item Env:PGPASSFILE
$ip=$network.Address
@"
{
 admin off
 skip_install_trust
 auto_https disable_redirects
 storage file_system {
  root "$unix/data/caddy"
 }
}
https://$ip {
 bind $ip 127.0.0.1
 tls internal
 header Strict-Transport-Security "max-age=86400"
 reverse_proxy 127.0.0.1:8080 {
  header_up Host $ip
  header_up X-Forwarded-Host $ip
  header_up X-Forwarded-Proto https
  header_up X-Forwarded-Port 443
  header_up X-Forwarded-For {remote_host}
  header_up -Forwarded
  header_up -X-Real-IP
 }
}
"@|Set-Content (Join-Path $Root 'config/Caddyfile') -Encoding ASCII
# Identity separation: built-in restricted accounts receive only required paths.
foreach($sid in @('*S-1-5-19','*S-1-5-20')){& icacls.exe $Root /grant "${sid}:(RX)"|Out-Null}
& icacls.exe $Root /grant '*S-1-5-32-545:(RX)'|Out-Null
& icacls.exe (Join-Path $Root 'manager') /grant '*S-1-5-32-545:(OI)(CI)RX'|Out-Null
foreach($dir in @('runtime','app','services')){& icacls.exe (Join-Path $Root $dir) /grant '*S-1-5-19:(OI)(CI)RX' '*S-1-5-20:(OI)(CI)RX'|Out-Null}
& icacls.exe (Join-Path $Root 'config') /grant '*S-1-5-19:(RX)'|Out-Null
foreach($file in @('runtime.properties','Caddyfile')){& icacls.exe (Join-Path $Root "config/$file") /grant '*S-1-5-19:R'|Out-Null}
& icacls.exe (Join-Path $Root 'data') /grant '*S-1-5-19:(RX)' '*S-1-5-20:(RX)'|Out-Null
New-Item -ItemType Directory (Join-Path $Root 'data/caddy')|Out-Null
& icacls.exe (Join-Path $Root 'data/caddy') /grant '*S-1-5-19:(OI)(CI)M'|Out-Null
& icacls.exe $data /grant '*S-1-5-20:(OI)(CI)M'|Out-Null
& icacls.exe (Join-Path $Root 'logs') /grant '*S-1-5-19:(OI)(CI)M' '*S-1-5-20:(OI)(CI)M'|Out-Null
Native "$bin/pg_ctl.exe" @('stop','-D',"`"$data`"",'-m','fast','-w') 'postgres-stop'
Native "$bin/pg_ctl.exe" @('register','-N','HRMIS-UAT-Postgres','-D',"`"$data`"",'-U','"NT AUTHORITY\NetworkService"','-S','auto') 'postgres-register'
foreach($part in @('App','Proxy')){
    $exe=if($part -eq 'App'){$java}else{Join-Path $Root 'runtime/caddy/caddy.exe'}
    $argsText=if($part -eq 'App'){'-jar "'+$jar+'" --spring.profiles.active=prod --spring.config.additional-location='+([uri](Join-Path $Root 'config/runtime.properties')).AbsoluteUri}else{'run --config "'+(Join-Path $Root 'config/Caddyfile')+'" --adapter caddyfile'}
    $dependency=if($part -eq 'App'){'HRMIS-UAT-Postgres'}else{'HRMIS-UAT-App'}
    $wrapper=Join-Path $Root "services/HRMIS-UAT-$part.exe";Copy-Item (Join-Path $Root 'runtime/WinSW.exe') $wrapper
    $xml='<service><id>HRMIS-UAT-'+$part+'</id><name>HRMIS UAT '+$part+'</name><executable>'+[Security.SecurityElement]::Escape($exe)+'</executable><arguments>'+[Security.SecurityElement]::Escape($argsText)+'</arguments><workingdirectory>'+[Security.SecurityElement]::Escape($Root)+'</workingdirectory><startmode>Automatic</startmode><depend>'+$dependency+'</depend><env name="DEBUG" value="false"/><env name="TRACE" value="false"/><serviceaccount><domain>NT AUTHORITY</domain><user>LocalService</user></serviceaccount><onfailure action="restart" delay="30 sec"/><onfailure action="restart" delay="60 sec"/><onfailure action="none"/><logpath>'+[Security.SecurityElement]::Escape((Join-Path $Root 'logs'))+'</logpath><log mode="roll-by-size"><sizeThreshold>10240</sizeThreshold><keepFiles>7</keepFiles></log></service>'
    $xml|Set-Content ([IO.Path]::ChangeExtension($wrapper,'xml')) -Encoding UTF8
    Native $wrapper @('install') "install-$part"
}
& sc.exe failure HRMIS-UAT-Postgres reset= 86400 actions= restart/30000/restart/60000/none/0|Out-Null
if($LASTEXITCODE){throw 'Cannot configure database recovery.'}
New-NetFirewallRule -DisplayName 'HRMIS UAT LAN HTTPS' -Direction Inbound -Action Allow -Protocol TCP -LocalPort 443 -LocalAddress $ip -RemoteAddress $network.Subnet -Profile $profileName -Program (Join-Path $Root 'runtime/caddy/caddy.exe')|Out-Null
@{purpose='LOCAL_UAT_NOT_OFFICIAL';baseCommit=$release.commit;workingTreeChangesPresent=$release.dirty;jarSha256=(Get-FileHash $jar).Hash;lanAddress=$ip;lanSubnet=$network.Subnet;database='hrmis_uat';schema='hrmis';migration=$release.schemaVersion;java=$release.java;preparedUtc=[DateTime]::UtcNow.ToString('o')}|ConvertTo-Json|Set-Content (Join-Path $Root 'deployment.json') -Encoding UTF8
$shell=New-Object -ComObject WScript.Shell
foreach($folder in @([Environment]::GetFolderPath('CommonDesktopDirectory'),[Environment]::GetFolderPath('CommonPrograms'))){$shortcut=$shell.CreateShortcut((Join-Path $folder 'HRMIS Server Manager.lnk'));$shortcut.TargetPath=Join-Path $Root 'manager/HRMIS-Server-Manager.exe';$shortcut.WorkingDirectory=Join-Path $Root 'manager';$shortcut.Save()}
Write-Output 'Installation prepared. Start Server to run health checks. Demo accounts and client trust must be completed before acceptance.'
