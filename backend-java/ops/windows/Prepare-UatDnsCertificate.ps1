param([string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'Dedicated local UAT installation only.'}
$deployment=Get-Content "$Root/deployment.json" -Raw | ConvertFrom-Json
if($deployment.purpose -ne 'LOCAL_UAT_NOT_OFFICIAL'){throw 'UAT marker required.'}
# Operator-only state. No DNS credentials, publication, validation acknowledgement,
# certificate deployment or changes to the running Caddy configuration here.
$env:POSHACME_HOME="$Root/config/acme"
New-Item -ItemType Directory -Path $env:POSHACME_HOME -Force | Out-Null
Import-Module "$Root/runtime/Posh-ACME/Posh-ACME.psd1" -Force
Set-PAServer LE_PROD
if(-not (Get-PAAccount)){New-PAAccount -AcceptTOS -Force | Out-Null}
$domain='uat-hrmis.andapangasinan.com'
$order=Get-PAOrder -Name $domain
if(-not $order){
    $random=[Security.Cryptography.RandomNumberGenerator]::Create()
    try {$bytes=New-Object byte[] 32;$random.GetBytes($bytes)} finally {$random.Dispose()}
    $pfxPassword=ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
    $order=New-PAOrder -Domain $domain -Name $domain -Plugin Manual -KeyLength 2048 -PfxPassSecure $pfxPassword
}
if($order.MainDomain -ne $domain){throw 'Unexpected certificate order domain.'}
$authorizations=@($order | Get-PAAuthorization)
if($authorizations.Count -ne 1 -or $authorizations[0].DNSId -ne $domain){throw 'Unexpected authorization scope.'}
$authorization=$authorizations[0]
if($authorization.status -ne 'pending'){throw "Order authorization is $($authorization.status); inspect before proceeding."}
$record=[ordered]@{type='TXT';host='_acme-challenge.uat-hrmis';fqdn="_acme-challenge.$domain";value=(Get-KeyAuthorization $authorization.DNS01Token -ForDNS);ttl='1 hour';authorizationExpires=$authorization.Expires;status='Awaiting explicit DNS owner publication approval'}
$record | ConvertTo-Json | Set-Content "$Root/public/uat-dns-challenge.json" -Encoding UTF8
$record | ConvertTo-Json
