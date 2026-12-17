param([string]$Root='C:\HRMIS')
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
if($Root -ne 'C:\HRMIS'){throw 'Dedicated UAT installation only.'}
if(-not ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)){throw 'Administrator PowerShell required to change these service identities.'}
$meta=Get-Content "$Root/deployment.json" -Raw | ConvertFrom-Json
if($meta.purpose -ne 'LOCAL_UAT_NOT_OFFICIAL'){throw 'UAT marker required.'}
foreach($name in @('HRMIS-UAT-Proxy','HRMIS-UAT-App')){
    $service=Get-CimInstance Win32_Service -Filter "Name='$name'"
    if($service.PathName.Trim('"') -ne "$Root\services\$name.exe"){throw 'Unexpected installed service path.'}
}
Stop-Service HRMIS-UAT-Proxy
Stop-Service HRMIS-UAT-App
foreach($name in @('HRMIS-UAT-App','HRMIS-UAT-Proxy')){
    $path="$Root/services/$name.xml"
    [xml]$config=Get-Content $path -Raw
    $config.service.serviceaccount.InnerXml='<domain>NT AUTHORITY</domain><user>LocalService</user>'
    $config.Save($path)
    $service=Get-CimInstance Win32_Service -Filter "Name='$name'"
    $result=Invoke-CimMethod -InputObject $service -MethodName Change -Arguments @{StartName='NT AUTHORITY\LocalService';StartPassword=''}
    if($result.ReturnValue -ne 0){throw "Service account change failed: $name return code $($result.ReturnValue)"}
}
Start-Service HRMIS-UAT-App
Start-Service HRMIS-UAT-Proxy
Get-CimInstance Win32_Service | Where-Object {$_.Name -in @('HRMIS-UAT-App','HRMIS-UAT-Proxy')} | Select-Object Name,State,StartName
