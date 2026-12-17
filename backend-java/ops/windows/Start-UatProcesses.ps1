param([string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'Startup scope is C:\HRMIS.'}
if(Test-Path (Join-Path $Root 'data/temporary-processes.json')){throw 'Inspect/stop the previous temporary processes before restarting.'}
$env:DEBUG='false';$env:TRACE='false'
$app=Start-Process -FilePath (Join-Path $Root 'runtime/java/bin/java.exe') -ArgumentList @('-jar','C:\HRMIS\app\hrmis.jar','--spring.profiles.active=prod','--spring.config.additional-location=file:C:/HRMIS/config/runtime.properties') -WorkingDirectory $Root -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $Root 'logs/app-console.log') -RedirectStandardError (Join-Path $Root 'logs/app-error.log')
$proxy=Start-Process -FilePath (Join-Path $Root 'runtime/caddy/caddy.exe') -ArgumentList @('run','--config','C:\HRMIS\config\Caddyfile','--adapter','caddyfile') -WorkingDirectory $Root -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $Root 'logs/proxy-console.log') -RedirectStandardError (Join-Path $Root 'logs/proxy-error.log')
@{app=$app.Id;proxy=$proxy.Id} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $Root 'data/temporary-processes.json') -Encoding ASCII
Write-Output 'Temporary hidden UAT processes started outside the IDE. Replace them with the reviewed Windows services before unattended UAT.'
