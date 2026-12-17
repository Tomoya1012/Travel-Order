param([Parameter(Mandatory)][string]$Repository,[Parameter(Mandatory)][string]$JavaHome,
      [Parameter(Mandatory)][string]$LanAddress,[string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'This reviewed local installer is scoped to C:\HRMIS.'}
if(Test-Path -LiteralPath $Root){throw 'Installation directory exists. Do not overwrite an existing deployment; inspect and resume explicitly.'}
if($LanAddress -notmatch '^192\.168\.\d{1,3}\.\d{1,3}$'){throw 'Review the LAN address before installation.'}
foreach($file in @('target/hrmis-0.0.1-SNAPSHOT.jar','.tools/postgresql-17.11-clients.zip','.tools/caddy.zip','.tools/WinSW-x64.exe')){
    if(-not (Test-Path -LiteralPath (Join-Path $Repository $file) -PathType Leaf)){throw "Required installation input missing: $file"}
}
if(-not (Test-Path -LiteralPath (Join-Path $JavaHome 'bin/java.exe'))){throw 'Verified Java runtime is missing.'}
$javaRelease=Get-Content -LiteralPath (Join-Path $JavaHome 'release') -Raw
if($javaRelease -notmatch '(?m)^JAVA_VERSION="(21\.[^"]+)"'){throw 'Java 21 is required.'}
$javaVersion=$Matches[1]
$commit=& git -c "safe.directory=$Repository" -C $Repository rev-parse HEAD
if($LASTEXITCODE -ne 0){throw 'Cannot record source commit.'}
$dirty=@(& git -c "safe.directory=$Repository" -C $Repository status --porcelain).Count -gt 0
New-Item -ItemType Directory -Path $Root | Out-Null
$owner=[Security.Principal.WindowsIdentity]::GetCurrent().Name
& icacls.exe $Root /inheritance:r /grant:r "${owner}:(OI)(CI)F" '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' | Out-Null
if($LASTEXITCODE -ne 0){throw 'Cannot protect installation directory.'}
foreach($folder in @('app','config','logs','backup','certs','data','runtime','services','public','ops')){New-Item -ItemType Directory -Path (Join-Path $Root $folder) | Out-Null}
Copy-Item -LiteralPath (Join-Path $Repository 'target/hrmis-0.0.1-SNAPSHOT.jar') -Destination (Join-Path $Root 'app/hrmis.jar')
Copy-Item -LiteralPath $JavaHome -Destination (Join-Path $Root 'runtime/java') -Recurse
Add-Type -AssemblyName System.IO.Compression.FileSystem
$jarArchive=[IO.Compression.ZipFile]::OpenRead((Join-Path $Root 'app/hrmis.jar'))
try {
    $jdbc=@($jarArchive.Entries | Where-Object {$_.FullName -match '^BOOT-INF/lib/postgresql-[^/]+\.jar$'})
    if($jdbc.Count -ne 1){throw 'Expected exactly one bundled PostgreSQL driver for the installed smoke helper.'}
    [IO.Compression.ZipFileExtensions]::ExtractToFile($jdbc[0],(Join-Path $Root 'runtime/postgres-jdbc.jar'),$false)
} finally {$jarArchive.Dispose()}
$jarArchive=[IO.Compression.ZipFile]::OpenRead((Join-Path $Root 'app/hrmis.jar'))
try {
    $jdbc=@($jarArchive.Entries | Where-Object {$_.FullName -match '^BOOT-INF/lib/postgresql-[^/]+\.jar$'})
    if($jdbc.Count -ne 1){throw 'Expected exactly one bundled PostgreSQL driver for the installed smoke helper.'}
    [IO.Compression.ZipFileExtensions]::ExtractToFile($jdbc[0],(Join-Path $Root 'runtime/postgres-jdbc.jar'),$false)
} finally {$jarArchive.Dispose()}
$archive=[IO.Compression.ZipFile]::OpenRead((Join-Path $Repository '.tools/postgresql-17.11-clients.zip'))
try {foreach($entry in $archive.Entries){
    if($entry.FullName -match '^pgsql/(bin|lib|share)/' -and $entry.Name){
        $relative=$entry.FullName.Substring(6);$target=Join-Path (Join-Path $Root 'runtime/postgres') $relative
        $base=[IO.Path]::GetFullPath((Join-Path $Root 'runtime/postgres'))+[IO.Path]::DirectorySeparatorChar
        if(-not [IO.Path]::GetFullPath($target).StartsWith($base,[StringComparison]::OrdinalIgnoreCase)){throw 'Archive path escaped runtime directory.'}
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$target,$false)
    }
}} finally {$archive.Dispose()}
$caddy=Join-Path $Root 'runtime/caddy';New-Item -ItemType Directory -Path $caddy | Out-Null
[IO.Compression.ZipFile]::ExtractToDirectory((Join-Path $Repository '.tools/caddy.zip'),$caddy)
foreach($service in @('App','Proxy')){Copy-Item -LiteralPath (Join-Path $Repository '.tools/WinSW-x64.exe') -Destination (Join-Path $Root "services/HRMIS-UAT-$service.exe")}
Copy-Item -Path (Join-Path $Repository 'ops/*') -Destination (Join-Path $Root 'ops') -Recurse
$random=[Security.Cryptography.RandomNumberGenerator]::Create()
function New-LocalSecret {$bytes=New-Object byte[] 32;$random.GetBytes($bytes);return ([BitConverter]::ToString($bytes)).Replace('-','').ToLowerInvariant()}
$secrets=[ordered]@{DbaUser='hrmis_uat_dba';DbaPassword=(New-LocalSecret);ReleaseUser='hrmis_release';ReleasePassword=(New-LocalSecret);RuntimeUser='hrmis_runtime';RuntimePassword=(New-LocalSecret)}
$secrets | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $Root 'config/database-secrets.json') -Encoding UTF8
@"
DB_URL=jdbc:postgresql://127.0.0.1:5432/hrmis_uat
DB_USERNAME=$($secrets.RuntimeUser)
DB_PASSWORD=$($secrets.RuntimePassword)
HRMIS_DB_SCHEMA=hrmis
spring.datasource.hikari.schema=hrmis
spring.jpa.properties.hibernate.default_schema=hrmis
spring.flyway.enabled=false
logging.file.name=C:/HRMIS/logs/application.log
logging.logback.rollingpolicy.max-file-size=10MB
logging.logback.rollingpolicy.max-history=7
logging.logback.rollingpolicy.total-size-cap=100MB
"@ | Set-Content -LiteralPath (Join-Path $Root 'config/runtime.properties') -Encoding ASCII
@"
DB_URL=jdbc:postgresql://127.0.0.1:5432/hrmis_uat
MIGRATION_DB_USERNAME=$($secrets.ReleaseUser)
MIGRATION_DB_PASSWORD=$($secrets.ReleasePassword)
HRMIS_DB_SCHEMA=hrmis
"@ | Set-Content -LiteralPath (Join-Path $Root 'config/release.properties') -Encoding ASCII
@"
{
    admin off
    skip_install_trust
    auto_https disable_redirects
    storage file_system {
        root C:/HRMIS/data/caddy
    }
    servers {
        protocols h1 h2
    }
}
http://$LanAddress {
    bind $LanAddress 127.0.0.1
    redir https://$LanAddress{uri} 308
}
https://$LanAddress {
    bind $LanAddress 127.0.0.1
    tls internal
    header Strict-Transport-Security "max-age=86400"
    reverse_proxy 127.0.0.1:8080 {
        header_up Host $LanAddress
        header_up X-Forwarded-Host $LanAddress
        header_up X-Forwarded-Proto https
        header_up X-Forwarded-Port 443
        header_up X-Forwarded-For {remote_host}
        header_up -Forwarded
        header_up -X-Real-IP
    }
}
"@ | Set-Content -LiteralPath (Join-Path $Root 'config/Caddyfile') -Encoding ASCII
foreach($service in @('App','Proxy')){
    $executable=if($service -eq 'App'){'C:\HRMIS\runtime\java\bin\java.exe'}else{'C:\HRMIS\runtime\caddy\caddy.exe'}
    $arguments=if($service -eq 'App'){'-jar C:\HRMIS\app\hrmis.jar --spring.profiles.active=prod --spring.config.additional-location=file:C:/HRMIS/config/runtime.properties'}else{'run --config C:\HRMIS\config\Caddyfile --adapter caddyfile'}
    $dependency=if($service -eq 'App'){'HRMIS-UAT-Postgres'}else{'HRMIS-UAT-App'}
    @"
<service>
  <id>HRMIS-UAT-$service</id><name>HRMIS UAT $service</name>
  <description>Local fictional-data UAT only; not official leave processing.</description>
  <executable>$executable</executable><arguments>$arguments</arguments>
  <workingdirectory>C:\HRMIS</workingdirectory><startmode>Automatic</startmode>
  <env name="DEBUG" value="false" /><env name="TRACE" value="false" />
  <depend>$dependency</depend><stoptimeout>30sec</stoptimeout>
  <onfailure action="restart" delay="15 sec" />
  <serviceaccount><domain>NT AUTHORITY</domain><user>LocalService</user></serviceaccount>
  <logpath>C:\HRMIS\logs</logpath><log mode="roll-by-size"><sizeThreshold>10240</sizeThreshold><keepFiles>7</keepFiles></log>
</service>
"@ | Set-Content -LiteralPath (Join-Path $Root "services/HRMIS-UAT-$service.xml") -Encoding UTF8
}
$manifest=[ordered]@{purpose='LOCAL_UAT_NOT_OFFICIAL';baseCommit=$commit;workingTreeChangesPresent=$dirty;jarSha256=(Get-FileHash (Join-Path $Root 'app/hrmis.jar') -Algorithm SHA256).Hash;preparedUtc=[DateTime]::UtcNow.ToString('o');lanAddress=$LanAddress;database='hrmis_uat';schema='hrmis';migration='19';java=$javaVersion;postgres='17.11';caddy='2.11.4';winsw='2.12.0'}
$manifest | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $Root 'deployment.json') -Encoding UTF8
$random.Dispose()
Write-Output 'UAT files prepared with private ACLs. Secrets were not printed. Database initialization and service installation remain separate steps.'
