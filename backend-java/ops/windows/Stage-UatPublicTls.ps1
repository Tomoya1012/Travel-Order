param([string]$Root='C:\HRMIS')
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'Dedicated UAT installation only.'}
$meta=Get-Content "$Root/deployment.json" -Raw | ConvertFrom-Json
if($meta.purpose -ne 'LOCAL_UAT_NOT_OFFICIAL'){throw 'UAT marker required.'}
$lanAddress=[string]$meta.lanAddress
$parsedAddress=$null
if(-not [Net.IPAddress]::TryParse($lanAddress,[ref]$parsedAddress) -or $parsedAddress.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork){throw 'Deployment manifest must contain a valid LAN IPv4 address.'}
$env:POSHACME_HOME="$Root/config/acme"
if(-not (Test-Path $env:POSHACME_HOME)){throw 'Protected ACME state required.'}
Import-Module "$Root/runtime/Posh-ACME/Posh-ACME.psd1"
Set-PAServer LE_PROD
$domain='uat-hrmis.andapangasinan.com'
$cert=Get-PACertificate -Name $domain
if(-not $cert -or @($cert.AllSANs).Count -ne 1 -or $cert.AllSANs[0] -ne $domain -or $cert.NotAfter -lt (Get-Date).AddDays(1)){throw 'Unexpected certificate scope or expiry.'}
$current=Get-Content "$Root/config/Caddyfile" -Raw
if($current.Contains($domain)){throw 'Hostname already configured; use a reviewed renewal procedure.'}
$folder="$Root/certs/uat-public-"+[DateTime]::UtcNow.ToString('yyyyMMddHHmmss')
New-Item -ItemType Directory $folder | Out-Null
Copy-Item -LiteralPath $cert.FullChainFile -Destination "$folder/fullchain.pem"
Copy-Item -LiteralPath $cert.KeyFile -Destination "$folder/private.key"
foreach($directory in @("$Root/certs",$folder)){
    & icacls.exe $directory /grant '*S-1-5-19:(RX)' | Out-Null
    if($LASTEXITCODE -ne 0){throw 'Certificate directory ACL failed.'}
}
foreach($file in @('fullchain.pem','private.key')){
    & icacls.exe "$folder/$file" /grant '*S-1-5-19:R' | Out-Null
    if($LASTEXITCODE -ne 0){throw 'Certificate file ACL failed.'}
}
$tlsFolder=$folder.Replace('\','/')
$addition=@"

https://$domain {
    bind $lanAddress 127.0.0.1
    tls $tlsFolder/fullchain.pem $tlsFolder/private.key
    header Strict-Transport-Security "max-age=86400"
    reverse_proxy 127.0.0.1:8080 {
        header_up Host $domain
        header_up X-Forwarded-Host $domain
        header_up X-Forwarded-Proto https
        header_up X-Forwarded-Port 443
        header_up X-Forwarded-For {remote_host}
        header_up -Forwarded
        header_up -X-Real-IP
    }
}
"@
$candidate="$Root/config/Caddyfile.uat-public.pending"
[IO.File]::WriteAllText($candidate,$current+$addition,[Text.UTF8Encoding]::new($false))
$p=Start-Process "$Root/runtime/caddy/caddy.exe" -ArgumentList @('validate','--config',$candidate,'--adapter','caddyfile') -WorkingDirectory $Root -WindowStyle Hidden -PassThru -Wait -RedirectStandardOutput "$Root/logs/uat-tls-validation.log" -RedirectStandardError "$Root/logs/uat-tls-validation-error.log"
if($p.ExitCode -ne 0){throw 'Caddy candidate validation failed; live config unchanged.'}
$backup="$Root/config/Caddyfile.before-public-"+[DateTime]::UtcNow.ToString('yyyyMMddHHmmss')
Copy-Item "$Root/config/Caddyfile" $backup
Copy-Item $candidate "$Root/config/Caddyfile" -Force
[ordered]@{hostname=$domain;notBeforeUtc=$cert.NotBefore.ToUniversalTime().ToString('o');notAfterUtc=$cert.NotAfter.ToUniversalTime().ToString('o');thumbprint=$cert.Thumbprint;fullChainSha256=(Get-FileHash "$folder/fullchain.pem").Hash;certificateDirectory=$folder;rollbackConfig=$backup;status='Validated and installed; proxy restart pending';renewal='Manual DNS-01; user owns renewal';preparedUtc=[DateTime]::UtcNow.ToString('o')} | ConvertTo-Json | Set-Content "$Root/public/uat-certificate-status.json"
Get-Content "$Root/public/uat-certificate-status.json"
