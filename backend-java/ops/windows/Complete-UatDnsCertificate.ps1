param([Parameter(Mandatory)][switch]$DnsPublicationApproved,[string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS' -or -not $DnsPublicationApproved){throw 'Explicit approval for the scoped UAT TXT publication is required.'}
$meta=Get-Content "$Root/deployment.json" -Raw | ConvertFrom-Json
if($meta.purpose -ne 'LOCAL_UAT_NOT_OFFICIAL'){throw 'UAT marker required.'}
$env:POSHACME_HOME="$Root/config/acme"
if(-not (Test-Path $env:POSHACME_HOME -PathType Container)){throw 'Protected ACME state is missing; do not fall back to another account.'}
Import-Module "$Root/runtime/Posh-ACME/Posh-ACME.psd1" -Force
Set-PAServer LE_PROD
$domain='uat-hrmis.andapangasinan.com'
$order=Get-PAOrder -Name $domain -Refresh
if(-not $order -or $order.MainDomain -ne $domain){throw 'Expected UAT order absent.'}
Set-PAOrder -Name $domain
$auth=@($order | Get-PAAuthorization)
if($auth.Count -ne 1 -or $auth[0].DNSId -ne $domain){throw 'Unexpected certificate scope.'}
if($auth[0].status -eq 'pending'){
    $expected=Get-KeyAuthorization $auth[0].DNS01Token -ForDNS
    foreach($server in @('ns2.wixdns.net','ns3.wixdns.net')){
        $records=@(Resolve-DnsName "_acme-challenge.$domain" -Type TXT -Server $server -DnsOnly -ErrorAction Stop)
        $values=@($records | Where-Object {$_.Type -eq 'TXT'} | ForEach-Object {$_.Strings -join ''})
        if($expected -notin $values){throw "Exact TXT is not visible on $server; do not acknowledge the challenge yet."}
    }
    if($auth[0].DNS01Status -eq 'pending'){$auth[0].DNS01Url | Send-ChallengeAck}
    for($attempt=0;$attempt -lt 15;$attempt++){
        $auth=@((Get-PAOrder -Name $domain) | Get-PAAuthorization)
        if($auth[0].status -ne 'pending'){break}
        Start-Sleep -Seconds 2
    }
}
if($auth[0].status -ne 'valid'){throw "Authorization state is $($auth[0].status); inspect before retrying."}
$order=Get-PAOrder -Name $domain -Refresh
if($order.status -eq 'ready'){$order | Submit-OrderFinalize}
$order=Get-PAOrder -Name $domain -Refresh
if($order.status -ne 'valid'){throw "Order state is $($order.status); no certificate deployment performed."}
$cert=$order | Complete-PAOrder
$cert | Select-Object Subject,AllSANs,NotBefore,NotAfter,CertFile,KeyFile,FullChainFile
Write-Output 'Certificate retrieved into protected operator state. DNS/proxy/service configuration has not been changed by this script.'
