Set-StrictMode -Version Latest

function Get-HrmisSubnet([string]$Address,[int]$Prefix) {
    $ip=$null
    if(-not [Net.IPAddress]::TryParse($Address,[ref]$ip) -or $ip.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork -or $Prefix -lt 8 -or $Prefix -gt 30){throw 'Select a supported private LAN.'}
    $b=$ip.GetAddressBytes()
    if(-not ($b[0] -eq 10 -or ($b[0] -eq 172 -and $b[1] -ge 16 -and $b[1] -le 31) -or ($b[0] -eq 192 -and $b[1] -eq 168))){throw 'Select a private office LAN.'}
    $minimum=if($b[0] -eq 10){8}elseif($b[0] -eq 172){12}else{16}
    if($Prefix -lt $minimum){throw 'Subnet would extend outside the private LAN.'}
    $network=for($i=0;$i -lt 4;$i++){$bits=[Math]::Min(8,[Math]::Max(0,$Prefix-8*$i));$mask=if($bits -eq 0){0}else{256-[Math]::Pow(2,8-$bits)};[int]$b[$i] -band [int]$mask}
    return ($network -join '.')+'/'+$Prefix
}

function Select-HrmisNetworks($Adapters,$Addresses) {
    @($Adapters | Where-Object {$_.Status -eq 'Up' -and $_.HardwareInterface} | ForEach-Object {
        $adapter=$_
        foreach($a in @($Addresses | Where-Object {$_.InterfaceIndex -eq $adapter.ifIndex -and $_.AddressState -eq 'Preferred'})){
            try {$subnet=Get-HrmisSubnet $a.IPAddress $a.PrefixLength} catch {continue}
            [pscustomobject]@{Name=$adapter.Name;Address=$a.IPAddress;Subnet=$subnet;InterfaceIndex=$adapter.ifIndex}
        }
    } | Sort-Object Name,Address)
}

function Get-HrmisManagerState($Services,[bool]$Database,[bool]$Readiness,[bool]$Liveness,[bool]$Https) {
    if(@($Services | Where-Object {$_ -ne 'Stopped'}).Count -eq 0){return 'STOPPED'}
    if(@($Services).Count -eq 3 -and @($Services | Where-Object {$_ -ne 'Running'}).Count -eq 0 -and $Database -and $Readiness -and $Liveness -and $Https){return 'READY'}
    return 'ATTENTION REQUIRED'
}

# The same ordered operations are used by the UI and deterministic state-machine tests.
# Probe and operation failures never produce READY. No destructive action is exposed.
function Invoke-HrmisControl([ValidateSet('Start','Stop','Restart')][string]$Action,
    [scriptblock]$Start,[scriptblock]$Stop,[scriptblock]$Probe,[scriptblock]$Progress,
    [scriptblock]$Pause={Start-Sleep -Milliseconds 500},[int]$Attempts=120) {
    if($Attempts -lt 1 -or $Attempts -gt 240){throw 'Invalid startup timeout.'}
    if($Action -eq 'Stop'){
        foreach($part in @('App','Proxy','Postgres')){& $Progress "Stopping $part";& $Stop $part}
        return 'STOPPED'
    }
    if($Action -eq 'Restart'){& $Progress 'Restarting application';& $Stop 'App'}
    foreach($part in @('Postgres','App','Proxy')) {
        & $Progress "Starting $part";& $Start $part
        $ready=$false
        for($n=0;$n -lt $Attempts;$n++){
            if(& $Probe $part){$ready=$true;break}
            & $Pause
        }
        if(-not $ready){throw "Starting $part timed out. Open Details or contact your IT administrator."}
    }
    if(-not (& $Probe 'All')){throw 'Final health checks failed. The server is not ready.'}
    return 'READY'
}

function Export-HrmisPublicCertificate([string]$Source,[string]$Destination) {
    $cert=[Security.Cryptography.X509Certificates.X509Certificate2]::new($Source)
    try {
        if($cert.HasPrivateKey){throw 'Only a public root certificate may be exported.'}
        [IO.File]::WriteAllBytes($Destination,$cert.Export([Security.Cryptography.X509Certificates.X509ContentType]::Cert))
    } finally {$cert.Dispose()}
}
