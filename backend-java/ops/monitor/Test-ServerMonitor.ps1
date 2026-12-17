$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'Monitor.Core.ps1')
$script:checks=0
function Assert-Monitor($Condition,$Message){if(-not $Condition){throw $Message};$script:checks++}
$states=[ordered]@{'HRMIS-UAT-App'='Running';'HRMIS-UAT-Postgres'='Running';'HRMIS-UAT-Proxy'='Running';Readiness='UP';Liveness='UP';'Database connectivity'='UP';'HTTPS proxy'='200'}
Assert-Monitor ((Get-MonitorHealth $states) -eq 'Healthy') 'Complete health should be healthy.'
$states['Database connectivity']='Unavailable'
Assert-Monitor ((Get-MonitorHealth $states) -eq 'Attention required') 'Running services cannot hide database failure.'
$states['Readiness']='Unavailable'
Assert-Monitor ((Get-MonitorHealth $states) -eq 'Down / attention required') 'Readiness failure must be visible.'
$states.Remove('Liveness')
Assert-Monitor ((Get-MonitorHealth $states) -ne 'Healthy') 'Missing probe cannot be healthy.'
$records=@(0..109 | ForEach-Object {[pscustomobject]@{id=[Guid]::NewGuid().ToString();time=[DateTimeOffset]::UtcNow.AddSeconds($_).ToString('o');username='fictional.employee';role='EMPLOYEE, PRIVATE_SENTINEL';action='LOGIN_SUCCESS';application=$null;decision=$null;password='PRIVATE_SENTINEL';cookie='PRIVATE_SENTINEL';after_data='PRIVATE_SENTINEL';ip_address='PRIVATE_SENTINEL'}})
$events=@(ConvertTo-MonitorEvents $records)
Assert-Monitor ($events.Count -eq 100) 'Feed must be bounded.'
Assert-Monitor ($events[0].Time -gt $events[99].Time) 'Feed must be newest first.'
Assert-Monitor (($events|ConvertTo-Json -Depth 4) -notmatch 'PRIVATE_SENTINEL|password|cookie|after_data|ip_address') 'Projection leaked a secret field.'
Assert-Monitor (($events[0].PSObject.Properties.Name -join ',') -eq 'Id,Time,User,Role,Message,Level') 'Only display fields are allowed.'
$records[0].action='UNRECOGNIZED_PRIVATE_PAYLOAD'
Assert-Monitor (@(ConvertTo-MonitorEvents @($records[0])).Count -eq 0) 'Unknown actions must not enter feed.'
$records[0].action='SUPPORTING_DOCUMENT_REVIEWED';$records[0].decision='REJECTED';$records[0].application=[Guid]::NewGuid().ToString()
$doc=@(ConvertTo-MonitorEvents @($records[0]))
Assert-Monitor ($doc[0].Level -eq 'Warnings' -and $doc[0].Message -like '*rejected') 'Document rejection should be a warning.'
$records[0].decision='PRIVATE_SENTINEL'
Assert-Monitor ((@(ConvertTo-MonitorEvents @($records[0]))|ConvertTo-Json) -notmatch 'PRIVATE_SENTINEL') 'Unknown document decision leaked.'
$records[0].id='invalid'
Assert-Monitor (@(ConvertTo-MonitorEvents @($records[0])).Count -eq 0) 'Invalid event identity must be discarded.'
$source=([IO.File]::ReadAllText((Join-Path $PSScriptRoot 'Monitor.Core.ps1'))+[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'Start-ServerMonitor.ps1')))
Assert-Monitor ($source -notmatch 'HttpListener|TcpListener|WebApplication|New-NetFirewallRule|Start-Service|Stop-Service|Restart-Service') 'Monitor must not expose a listener or service controls.'
Assert-Monitor ($source -match "DB_USERNAME'\] -ne 'hrmis_runtime'" -and $source -match 'default_transaction_read_only=on') 'Restricted runtime and read-only DB probes are required.'
foreach($file in @('Monitor.Core.ps1','Start-ServerMonitor.ps1','Test-ServerMonitor.ps1')) {
    $tokens=$null;$parseErrors=$null
    [void][Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot $file),[ref]$tokens,[ref]$parseErrors)
    Assert-Monitor ($parseErrors.Count -eq 0) "$file syntax failure."
}
Write-Output "$script:checks monitor checks passed. Native UI creates no network listener."
