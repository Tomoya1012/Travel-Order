param([Parameter(Mandatory)][string]$ApprovedSubnet,[ValidateSet('Private','Public')][string]$NetworkProfile='Private',[string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'Installer scope is C:\HRMIS.'}
if(-not ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)){throw 'Run this reviewed installer in an administrator PowerShell session.'}
if($ApprovedSubnet -notmatch '^192\.168\.\d{1,3}\.0/24$'){throw 'Provide the approved LAN /24; no internet-wide firewall rule is allowed.'}
$manifest=Get-Content (Join-Path $Root 'deployment.json') -Raw | ConvertFrom-Json
if((Get-FileHash (Join-Path $Root 'app/hrmis.jar') -Algorithm SHA256).Hash -ne $manifest.jarSha256){throw 'Deployed JAR differs from deployment manifest.'}
foreach($service in @('HRMIS-UAT-Postgres','HRMIS-UAT-App','HRMIS-UAT-Proxy')){if(Get-Service $service -ErrorAction SilentlyContinue){throw 'Existing HRMIS service found; use controlled restart, not reinstallation.'}}
if(-not (Test-Path (Join-Path $Root 'data/postgres/PG_VERSION'))){throw 'Initialize and migrate the dedicated UAT database first.'}
if(Test-Path (Join-Path $Root 'data/temporary-processes.json')){
    $temporary=Get-Content (Join-Path $Root 'data/temporary-processes.json') -Raw | ConvertFrom-Json
    foreach($processId in @($temporary.app,$temporary.proxy)){
        $process=Get-Process -Id $processId -ErrorAction SilentlyContinue
        if($process){if(-not $process.Path.StartsWith('C:\HRMIS\runtime\',[StringComparison]::OrdinalIgnoreCase)){throw 'Temporary PID now belongs to an unrelated process.'};Stop-Process -Id $processId}
    }
    Remove-Item -LiteralPath (Join-Path $Root 'data/temporary-processes.json')
}
& (Join-Path $Root 'runtime/postgres/bin/pg_ctl.exe') stop -D (Join-Path $Root 'data/postgres') -m fast *> (Join-Path $Root 'logs/pre-service-stop.log')
if($LASTEXITCODE -ne 0){throw 'PostgreSQL did not stop cleanly. Inspect before registering services.'}
# No unrelated firewall rules, accounts, machine policy, DNS or reboot settings are changed.
foreach($sid in @('*S-1-5-19','*S-1-5-20')){& icacls.exe $Root /grant "${sid}:(RX)" | Out-Null}
foreach($folder in @('runtime','services','app','ops')){& icacls.exe (Join-Path $Root $folder) /grant '*S-1-5-19:(OI)(CI)RX' '*S-1-5-20:(OI)(CI)RX' | Out-Null}
& icacls.exe (Join-Path $Root 'config') /grant '*S-1-5-19:(RX)' | Out-Null
foreach($file in @('runtime.properties','Caddyfile')){& icacls.exe (Join-Path $Root "config/$file") /grant '*S-1-5-19:R' | Out-Null}
& icacls.exe (Join-Path $Root 'data') /grant '*S-1-5-19:(RX)' '*S-1-5-20:(RX)' | Out-Null
New-Item -ItemType Directory -Force (Join-Path $Root 'data/caddy') | Out-Null
& icacls.exe (Join-Path $Root 'data/caddy') /grant '*S-1-5-19:(OI)(CI)M' | Out-Null
& icacls.exe (Join-Path $Root 'data/postgres') /grant '*S-1-5-20:(OI)(CI)M' | Out-Null
& icacls.exe (Join-Path $Root 'logs') /grant '*S-1-5-19:(OI)(CI)M' '*S-1-5-20:(OI)(CI)M' | Out-Null
& (Join-Path $Root 'runtime/postgres/bin/pg_ctl.exe') register -N HRMIS-UAT-Postgres -D (Join-Path $Root 'data/postgres') -U 'NT AUTHORITY\NetworkService' -S auto
if($LASTEXITCODE -ne 0){throw 'PostgreSQL service registration failed.'}
foreach($service in @('App','Proxy')){& (Join-Path $Root "services/HRMIS-UAT-$service.exe") install;if($LASTEXITCODE -ne 0){throw "$service service installation failed."}}
foreach($name in @('HRMIS-UAT-App','HRMIS-UAT-Proxy')){
    $installed=Get-CimInstance Win32_Service -Filter "Name='$name'"
    if($installed.StartName -ne 'NT AUTHORITY\LocalService'){throw "$name was not installed as LocalService; correct the account before startup."}
}
New-NetFirewallRule -DisplayName 'HRMIS UAT LAN HTTPS' -Direction Inbound -Action Allow -Protocol TCP -LocalPort 443 -RemoteAddress $ApprovedSubnet -LocalAddress $manifest.lanAddress -Profile $NetworkProfile -Program (Join-Path $Root 'runtime/caddy/caddy.exe') | Out-Null
Start-Service HRMIS-UAT-Postgres
Start-Service HRMIS-UAT-App
Start-Service HRMIS-UAT-Proxy
Get-Service HRMIS-UAT-Postgres,HRMIS-UAT-App,HRMIS-UAT-Proxy | Select-Object Name,Status
Write-Output 'Only HRMIS services and the subnet-scoped Caddy web rule were installed. Verify readiness/TLS and access from a second approved PC.'
