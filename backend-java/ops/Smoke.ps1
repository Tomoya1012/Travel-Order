param([Parameter(Mandatory)][uri]$HttpsBase,[Parameter(Mandatory)][uri]$HttpBase)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Net.Http
if($HttpsBase.Scheme -ne 'https' -or $HttpBase.Scheme -ne 'http' -or $HttpsBase.Host -ne $HttpBase.Host){throw 'Supply matching HTTP and HTTPS origins.'}
$handler=New-Object Net.Http.HttpClientHandler
$handler.AllowAutoRedirect=$false
$client=New-Object Net.Http.HttpClient($handler)
$client.Timeout=[TimeSpan]::FromSeconds(20)
try {
    $redirect=$client.GetAsync($HttpBase).GetAwaiter().GetResult()
    if([int]$redirect.StatusCode -notin @(301,308) -or $redirect.Headers.Location.Scheme -ne 'https' -or $redirect.Headers.Location.Host -ne $HttpsBase.Host){throw 'HTTP-to-HTTPS redirect failed.'}
    $login=$client.GetAsync([uri]::new($HttpsBase,'/login')).GetAwaiter().GetResult()
    if([int]$login.StatusCode -ne 200 -or -not $login.Headers.Contains('Strict-Transport-Security') -or -not $login.Headers.Contains('Content-Security-Policy') -or -not $login.Headers.Contains('X-Frame-Options')){throw 'HTTPS/login/security headers failed.'}
    foreach($cookie in $login.Headers.GetValues('Set-Cookie')){if($cookie -match 'JSESSIONID' -and ($cookie -notmatch 'Secure' -or $cookie -notmatch 'HttpOnly' -or $cookie -notmatch 'SameSite=Lax')){throw 'Unsafe session cookie.'}}
    foreach($path in @('/actuator/health/liveness','/actuator/health/readiness')){
        $response=$client.GetAsync([uri]::new($HttpsBase,$path)).GetAwaiter().GetResult()
        $body=$response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
        if([int]$response.StatusCode -ne 200 -or $body.status -ne 'UP' -or @($body.PSObject.Properties).Count -ne 1){throw 'Safe health/readiness failed.'}
    }
    foreach($path in @('/employees','/hr-certification/leave','/actuator/env')){
        $response=$client.GetAsync([uri]::new($HttpsBase,$path)).GetAwaiter().GetResult()
        if([int]$response.StatusCode -notin @(302,401,403,404)){throw 'Unauthenticated access was not blocked.'}
    }
    Write-Output 'Read-only external smoke checks passed. Complete the authenticated staging checklist separately.'
} finally {$client.Dispose();$handler.Dispose()}
