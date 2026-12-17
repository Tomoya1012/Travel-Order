$ErrorActionPreference='Stop'
. "$PSScriptRoot/Manager.Core.ps1"
$script:checks=0
function Check($condition,$message){if(-not $condition){throw $message};$script:checks++}
function Reject([scriptblock]$action){$failed=$false;try{& $action | Out-Null}catch{$failed=$true};Check $failed 'Unsafe input was accepted.'}
Check ((Get-HrmisSubnet '192.168.42.157' 24) -eq '192.168.42.0/24') 'Subnet calculation'
Check ((Get-HrmisSubnet '10.5.6.7' 20) -eq '10.5.0.0/20') 'Non-/24 subnet'
Reject {Get-HrmisSubnet '8.8.8.8' 24}
Reject {Get-HrmisSubnet '192.168.42.1' 8}
Reject {Get-HrmisSubnet '127.0.0.1' 24}
Reject {Get-HrmisSubnet '172.32.0.1' 24}
$adapters=@([pscustomobject]@{Name='Office Ethernet';Status='Up';HardwareInterface=$true;ifIndex=4},[pscustomobject]@{Name='Virtual';Status='Up';HardwareInterface=$false;ifIndex=5})
$addresses=@([pscustomobject]@{InterfaceIndex=4;AddressState='Preferred';IPAddress='10.5.6.7';PrefixLength=24},[pscustomobject]@{InterfaceIndex=5;AddressState='Preferred';IPAddress='192.168.8.1';PrefixLength=24})
$net=@(Select-HrmisNetworks $adapters $addresses)
Check ($net.Count -eq 1 -and $net[0].Address -eq '10.5.6.7') 'Physical adapter selection'
Check ((Get-HrmisManagerState @('Running','Running','Running') $true $true $true $true) -eq 'READY') 'Ready state'
Check ((Get-HrmisManagerState @('Running','Running','Running') $true $true $true $false) -ne 'READY') 'HTTPS required'
Check ((Get-HrmisManagerState @('Running','Running','Running') $false $true $true $true) -ne 'READY') 'Database required'
Check ((Get-HrmisManagerState @('Stopped','Stopped','Stopped') $false $false $false $false) -eq 'STOPPED') 'Stopped state'
$script:sequence=[Collections.Generic.List[string]]::new()
$start={param($part) $script:sequence.Add('start:'+ $part)}
$stop={param($part) $script:sequence.Add('stop:'+ $part)}
$probe={param($part) $script:sequence.Add('probe:'+ $part);return $true}
$result=Invoke-HrmisControl Start $start $stop $probe {} {} 2
Check ($result -eq 'READY') 'Start result'
Check (($script:sequence -join ',') -eq 'start:Postgres,probe:Postgres,start:App,probe:App,start:Proxy,probe:Proxy,probe:All') 'Dependency/health order'
$script:sequence.Clear()
Check ((Invoke-HrmisControl Stop $start $stop $probe {} {} 2) -eq 'STOPPED') 'Stop result'
Check (($script:sequence -join ',') -eq 'stop:App,stop:Proxy,stop:Postgres') 'Database stopped last'
$script:sequence.Clear()
Invoke-HrmisControl Restart $start $stop $probe {} {} 2 | Out-Null
Check ($script:sequence[0] -eq 'stop:App' -and -not $script:sequence.Contains('stop:Postgres')) 'App-only restart'
Reject {Invoke-HrmisControl Start $start $stop {return $false} {} {} 2}
Reject {Invoke-HrmisControl Start {throw 'Service unavailable'} $stop $probe {} {} 2}
Reject {Invoke-HrmisControl Start $start $stop {param($p) return $p -ne 'All'} {} {} 2}
Write-Output "$script:checks manager checks passed. No services or databases changed."
