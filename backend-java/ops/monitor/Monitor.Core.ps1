Set-StrictMode -Version Latest

function Read-MonitorProperties([string]$Path) {
    $values=@{}
    foreach($line in [IO.File]::ReadAllLines($Path)) {
        if($line -match '^\s*([^#!][^=]*?)\s*=(.*)$') { $values[$matches[1].Trim()]=$matches[2].Trim() }
    }
    return $values
}

function ConvertTo-MonitorEvents($Rows) {
    $labels=@{
        LOGIN_SUCCESS='Logged in'; LOGIN_FAILURE='Login failed'; LOGOUT_SUCCESS='Logged out'
        PASSWORD_CHANGED='Password changed'; PASSWORD_RESET='Assisted password recovery'; EMERGENCY_ACCOUNT_RECOVERED='Assisted account recovery'
        DRAFT_CREATED='Draft created'; SUBMITTED='Leave submitted'; EMPLOYEE_RESUBMITTED='Leave resubmitted'
        DEPARTMENT_HEAD_RETURNED='Returned for correction'; DEPARTMENT_HEAD_RECOMMENDED='Head recommended'
        DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL='Head not recommended'; APPROVING_AUTHORITY_APPROVED='Authority approved'
        APPROVING_AUTHORITY_DISAPPROVED='Authority disapproved'; HR_CERTIFIED_FINALIZED='HR certified and finalized'
        SUPPORTING_DOCUMENT_UPLOADED='Supporting document uploaded'; SUPPORTING_DOCUMENT_REVIEWED='Supporting document reviewed'
    }
    @($Rows | Where-Object { $null -ne $_ -and $labels.ContainsKey([string]$_.action) } | ForEach-Object {
        $row=$_; $eventId=[Guid]::Empty; $application=[Guid]::Empty; $time=[DateTimeOffset]::MinValue
        if(-not [Guid]::TryParse([string]$row.id,[ref]$eventId) -or -not [DateTimeOffset]::TryParse([string]$row.time,[ref]$time)){ return }
        $message=$labels[[string]$row.action]
        if([Guid]::TryParse([string]$row.application,[ref]$application)) { $message += ' | Leave '+$application.ToString() }
        if($row.action -eq 'SUPPORTING_DOCUMENT_REVIEWED' -and $row.decision -in @('ACCEPTED','REJECTED')) { $message += ' | '+$row.decision.ToLowerInvariant() }
        if($row.PSObject.Properties['category'] -and $row.category -in @('MEDICAL_CERTIFICATE','AFFIDAVIT','TRAVEL_AUTHORITY','OTHER_REQUIRED_SUPPORT')) { $message += ' | '+($row.category -replace '_',' ').ToLowerInvariant() }
        $user=([string]$row.username -replace '[\p{C}]',''); if($user.Length -gt 100){$user=$user.Substring(0,100)}
        $knownRoles=@([string]$row.role -split ',\s*' | Where-Object { $_ -in @('EMPLOYEE','DEPARTMENT_HEAD','MAYOR','VICE_MAYOR','HR','SYSTEM_ADMIN') })
        [pscustomobject]@{Id=$eventId.ToString();Time=$time;User=$user;Role=($knownRoles -join ', ');Message=$message;Level=$(if($row.action -eq 'LOGIN_FAILURE' -or $row.decision -eq 'REJECTED'){'Warnings'}else{'Activity'})}
    } | Sort-Object @{Expression='Time';Descending=$true},@{Expression='Id';Descending=$true} | Select-Object -First 100)
}

function Get-MonitorHealth($States) {
    $required=@('HRMIS-UAT-App','HRMIS-UAT-Postgres','HRMIS-UAT-Proxy','Readiness','Liveness','Database connectivity','HTTPS proxy')
    $failed=@($required | Where-Object { -not $States.Contains($_) -or $States[$_] -notin @('Running','UP','200') })
    if($failed.Count -eq 0){return 'Healthy'}
    if($States['Readiness'] -eq 'UP' -and $States['Liveness'] -eq 'UP'){return 'Attention required'}
    return 'Down / attention required'
}

function Read-MonitorDatabase([string]$Root) {
    # Credentials stay in process memory/environment; never in arguments, output or the feed.
    $config=Read-MonitorProperties (Join-Path $Root 'config\runtime.properties')
    if($config['DB_URL'] -notmatch '^jdbc:postgresql://127\.0\.0\.1:5432/hrmis_uat$' -or $config['DB_USERNAME'] -ne 'hrmis_runtime') {
        throw 'Monitor requires the restricted loopback UAT runtime account.'
    }
    $start=New-Object Diagnostics.ProcessStartInfo
    $start.FileName=Join-Path $Root 'runtime\postgres\bin\psql.exe'
    $start.Arguments='-X -q -t -A -w -v ON_ERROR_STOP=1'
    $start.UseShellExecute=$false; $start.CreateNoWindow=$true
    $start.RedirectStandardInput=$true; $start.RedirectStandardOutput=$true; $start.RedirectStandardError=$true
    $start.EnvironmentVariables['PGHOST']='127.0.0.1';$start.EnvironmentVariables['PGPORT']='5432'
    $start.EnvironmentVariables['PGDATABASE']='hrmis_uat';$start.EnvironmentVariables['PGUSER']='hrmis_runtime'
    $start.EnvironmentVariables['PGPASSWORD']=$config['DB_PASSWORD'];$start.EnvironmentVariables['PGCONNECT_TIMEOUT']='2'
    $start.EnvironmentVariables['PGOPTIONS']='-c default_transaction_read_only=on -c statement_timeout=3000'
    $process=New-Object Diagnostics.Process; $process.StartInfo=$start
    try {
        [void]$process.Start()
        $output=$process.StandardOutput.ReadToEndAsync();$errorOutput=$process.StandardError.ReadToEndAsync()
        # Check privilege BEFORE querying audit records, independently of schema availability.
        $guard=[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'privilege.sql'))
        # psql \gset + \if fail closed, without creating any DB objects or granting rights.
        $scriptSql=$guard+"`n\gset`n\if :monitor_safe`n"+[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'activity.sql'))+"`n\else`n\quit 3`n\endif`n"
        $process.StandardInput.Write($scriptSql);$process.StandardInput.Close()
        if(-not $process.WaitForExit(5000)){$process.Kill();throw 'Database probe timed out.'}
        if($process.ExitCode -ne 0){throw 'Database probe unavailable or account privilege rejected.'}
        $lines=@($output.Result -split '\r?\n' | Where-Object { $_.Trim() })
        if($lines.Count -ne 2){throw 'Unexpected database probe response.'}
        $meta=$lines[0] | ConvertFrom-Json
        if(-not $meta.safeRole){throw 'Privileged database account rejected.'}
        [pscustomobject]@{Version=[string]$meta.schemaVersion;Events=@(ConvertTo-MonitorEvents ($lines[1] | ConvertFrom-Json))}
    } finally { $start.EnvironmentVariables.Remove('PGPASSWORD');$config.Clear();$process.Dispose() }
}

function Get-MonitorSnapshot([string]$Root,[string]$Url) {
    $states=[ordered]@{}
    foreach($name in @('HRMIS-UAT-App','HRMIS-UAT-Postgres','HRMIS-UAT-Proxy')) {
        $service=Get-Service -Name $name -ErrorAction SilentlyContinue
        $states[$name]=if($service){[string]$service.Status}else{'Unavailable'}
    }
    foreach($kind in @('Readiness','Liveness')) {
        try {$result=Invoke-RestMethod ('http://127.0.0.1:8080/actuator/health/'+$kind.ToLowerInvariant()) -TimeoutSec 1;$states[$kind]=[string]$result.status}
        catch {$states[$kind]='Unavailable'}
    }
    try {$result=Invoke-WebRequest ($Url+'/login') -UseBasicParsing -TimeoutSec 2;$states['HTTPS proxy']=[string]$result.StatusCode}
    catch {$states['HTTPS proxy']='Unavailable'}
    $events=@();$schema='Unavailable'
    try {$db=Read-MonitorDatabase $Root;$states['Database connectivity']='UP';$events=@($db.Events);$schema=$db.Version}
    catch {$states['Database connectivity']='Unavailable'}
    $uptime='Unavailable'
    if($states['HRMIS-UAT-App'] -eq 'Running') {
        try {
            $service=Get-CimInstance Win32_Service -Filter "Name='HRMIS-UAT-App'"
            $java=Get-CimInstance Win32_Process -Filter "ParentProcessId=$($service.ProcessId) AND Name='java.exe'"
            if($java){$uptime=((Get-Date)-$java.CreationDate).ToString('d\.hh\:mm\:ss')}
        } catch { }
    }
    $backup='None verified';$backupId=''
    try {
        $manifest=Get-ChildItem (Join-Path $Root 'backup') -Filter '*.json' | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
        if($manifest) {
            $m=Get-Content -LiteralPath $manifest.FullName -Raw | ConvertFrom-Json
            if($m.archive -match '^hrmis_[A-Za-z0-9_]+\.dump$' -and $m.sha256 -match '^[A-Fa-f0-9]{64}$' -and (Test-Path -LiteralPath (Join-Path $Root ('backup\'+$m.archive)))) {
                $backup=([DateTimeOffset]::Parse($m.createdUtc)).ToLocalTime().ToString('yyyy-MM-dd HH:mm:ss')+' (backup manifest)';$backupId=$manifest.Name
            }
        }
    } catch { $backup='Unavailable' }
    $jarHash='Unavailable';$git='Unavailable';$java='Unavailable'
    try {
        $jarHash=(Get-FileHash -LiteralPath (Join-Path $Root 'app\hrmis.jar') -Algorithm SHA256).Hash
        $deployment=Get-Content (Join-Path $Root 'deployment.json') -Raw | ConvertFrom-Json
        if($deployment.jarSha256 -eq $jarHash){$git=$deployment.baseCommit+$(if($deployment.workingTreeChangesPresent){' + reviewed working tree'}else{''})}
        else{$git='Unrecorded build (JAR differs from deployment record)'}
        $javaRelease=Read-MonitorProperties (Join-Path $Root 'runtime\java\release')
        $java=$javaRelease['JAVA_VERSION'].Trim('"')
    } catch { }
    [pscustomobject]@{States=$states;Health=(Get-MonitorHealth $states);Events=$events;Schema=$schema;Uptime=$uptime;Backup=$backup;BackupId=$backupId;Time=[DateTimeOffset]::Now;JarHash=$jarHash;Git=$git;Java=$java}
}

function Read-MonitorBranding([string]$Jar,[string]$ConfigPath) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip=[IO.Compression.ZipFile]::OpenRead($Jar)
    try {
        $entry=$zip.GetEntry('BOOT-INF/classes/branding.properties')
        if(-not $entry){throw 'This JAR does not contain shared branding.'}
        $reader=New-Object IO.StreamReader($entry.Open());try{$text=$reader.ReadToEnd()}finally{$reader.Dispose()}
        $branding=@{};foreach($line in ($text -split '\r?\n')){if($line -match '^(hrmis\.branding\.[^=]+)=(.*)$'){$branding[$matches[1]]=$matches[2]}}
        if($ConfigPath -and (Test-Path -LiteralPath $ConfigPath)) {
            $runtime=Read-MonitorProperties $ConfigPath
            foreach($key in @('hrmis.branding.logo-path','hrmis.branding.lgu-name','hrmis.branding.system-name')) {
                if($runtime.ContainsKey($key)){$branding[$key]=$runtime[$key]}
            }
            $runtime.Clear()
        }
        $logo=$branding['hrmis.branding.logo-path']
        if($logo -notmatch '^/images/[A-Za-z0-9_-]+\.(png|jpg)$'){throw 'Native monitor branding requires a PNG or JPG local logo.'}
        $logoEntry=$zip.GetEntry('BOOT-INF/classes/static'+$logo)
        if(-not $logoEntry -or $logoEntry.Length -gt 2097152){throw 'Shared logo is missing or too large.'}
        $stream=$logoEntry.Open();$memory=New-Object IO.MemoryStream
        try{$stream.CopyTo($memory);$bytes=$memory.ToArray()}finally{$stream.Dispose();$memory.Dispose()}
        $manifest=$zip.GetEntry('META-INF/MANIFEST.MF');$reader=New-Object IO.StreamReader($manifest.Open())
        try{$manifestText=$reader.ReadToEnd()}finally{$reader.Dispose()}
        $version=if($manifestText -match '(?m)^Implementation-Version: (.+)'){$matches[1].Trim()}else{'Unavailable'}
        [pscustomobject]@{Lgu=$branding['hrmis.branding.lgu-name'];System=$branding['hrmis.branding.system-name'];Logo=$bytes;Version=$version}
    } finally {$zip.Dispose()}
}
