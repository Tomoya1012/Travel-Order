param([Parameter(Mandatory)][string]$Root,[ValidateSet('Probe','Setup','Start','Stop','Restart')][string]$Action='Probe')
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Manager.Core.ps1"
. "$PSScriptRoot/Monitor.Core.ps1"
$manifest=Join-Path $Root 'deployment.json'
if(-not(Test-Path $manifest)){
    if($Action -eq 'Setup'){& "$PSScriptRoot/Setup.ps1" -Root $Root | Out-Null}
    else{return [pscustomobject]@{Installed=$false;State='NOT INSTALLED';Url='';Details='Click START SERVER to install the demonstration runtime. Administrator permission is required.';Events=@()}}
}
$m=Get-Content $manifest -Raw | ConvertFrom-Json
if($m.purpose -ne 'LOCAL_UAT_NOT_OFFICIAL'){throw 'Unexpected installation purpose.'}
$url='https://'+$m.lanAddress
$net=@(Select-HrmisNetworks @(Get-NetAdapter) @(Get-NetIPAddress -AddressFamily IPv4))
$networkMatches=@($net|Where-Object {$_.Address -eq $m.lanAddress}).Count -eq 1
if(-not $networkMatches -and $Action -in @('Start','Restart','Setup')){throw 'The LAN address changed. Have IT review the selected interface and scoped firewall before starting.'}
$probe={param($part)
    try {
        switch($part){
            'Postgres' { $p=Start-Process (Join-Path $Root 'runtime/postgres/bin/pg_isready.exe') -ArgumentList @('-h','127.0.0.1','-p','5432','-t','2') -WindowStyle Hidden -PassThru -Wait -RedirectStandardOutput (Join-Path $Root 'logs/manager-db-check.log') -RedirectStandardError (Join-Path $Root 'logs/manager-db-check-error.log');return $p.ExitCode -eq 0 }
            'App' {return (Invoke-RestMethod 'http://127.0.0.1:8080/actuator/health/readiness' -TimeoutSec 3).status -eq 'UP'}
            'Proxy' {return (Invoke-WebRequest ($url+'/login') -UseBasicParsing -TimeoutSec 3).StatusCode -eq 200}
            'All' { $s=Get-MonitorSnapshot $Root $url;return $s.Health -eq 'Healthy' }
        }
    }catch{return $false}
    return $false
}
$start={param($part)
    $service=Get-Service ('HRMIS-UAT-'+$part) -ErrorAction Stop
    if($service.Status -ne 'Running'){Start-Service $service.Name;$service.WaitForStatus('Running',[TimeSpan]::FromSeconds(30))}
}
$stop={param($part)
    $service=Get-Service ('HRMIS-UAT-'+$part) -ErrorAction Stop
    if($service.Status -ne 'Stopped'){Stop-Service $service.Name;$service.WaitForStatus('Stopped',[TimeSpan]::FromSeconds(45))}
}
if($Action -in @('Start','Stop','Restart')){Invoke-HrmisControl $Action $start $stop $probe {} | Out-Null}
$snapshot=Get-MonitorSnapshot $Root $url
$states=@('HRMIS-UAT-Postgres','HRMIS-UAT-App','HRMIS-UAT-Proxy'|ForEach-Object {$snapshot.States[$_]})
$state=Get-HrmisManagerState $states ($snapshot.States['Database connectivity'] -eq 'UP') ($snapshot.States.Readiness -eq 'UP') ($snapshot.States.Liveness -eq 'UP') ($snapshot.States['HTTPS proxy'] -eq '200')
if(-not $networkMatches){$state='ATTENTION REQUIRED'}
$details="LAN: $($m.lanAddress) | Database: $($snapshot.States['Database connectivity']) | HTTPS: $($snapshot.States['HTTPS proxy'])`r`nSchema: $($snapshot.Schema) | Uptime: $($snapshot.Uptime)`r`nLast backup: $($snapshot.Backup)`r`nRelease: $($snapshot.Git)`r`nJAR SHA-256: $($snapshot.JarHash)"
if(-not $networkMatches){$details="LAN address changed. IT must review the binding/firewall; the old URL is not ready.`r`n"+$details}
[pscustomobject]@{Installed=$true;State=$state;Url=$url;Details=$details;Events=@($snapshot.Events)}
