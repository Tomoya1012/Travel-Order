param(
    [string]$Root='C:\HRMIS',
    [string]$Url='https://192.168.1.5',
    [string]$BrandingJar,
    [switch]$Preview,
    [string]$PreviewScreenshot
)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'Monitor.Core.ps1')
if($Url -notmatch '^https://(192\.168\.1\.5|uat-hrmis\.andapangasinan\.com)$'){throw 'Use the designated UAT HTTPS address.'}
Add-Type -AssemblyName System.Windows.Forms,System.Drawing
[Windows.Forms.Application]::EnableVisualStyles()
if(-not $BrandingJar){$BrandingJar=Join-Path $Root 'app\hrmis.jar'}
$branding=Read-MonitorBranding $BrandingJar (Join-Path $Root 'config\runtime.properties')
$hash=(Get-FileHash -LiteralPath $BrandingJar -Algorithm SHA256).Hash
$git='Unavailable';$javaVersion='Unavailable'
try {
    $deployment=Get-Content (Join-Path $Root 'deployment.json') -Raw | ConvertFrom-Json
    if($deployment.jarSha256 -eq $hash){$git=$deployment.baseCommit}else{$git='Unrecorded build (JAR differs from deployment record)'}
    $javaVersion=$deployment.java+' (deployment record)'
} catch { }
$form=New-Object Windows.Forms.Form
$form.Text='HRMIS Server Monitor';$form.Size=New-Object Drawing.Size(1180,900);$form.MinimumSize=New-Object Drawing.Size(900,760)
$form.StartPosition='CenterScreen';$form.BackColor=[Drawing.ColorTranslator]::FromHtml('#F5F7FB')
$form.Font=New-Object Drawing.Font('Segoe UI',10)
$layout=New-Object Windows.Forms.TableLayoutPanel;$layout.Dock='Fill';$layout.ColumnCount=1;$layout.RowCount=7;$layout.Padding=New-Object Windows.Forms.Padding(20)
foreach($height in @(86,50,175,145,48,40)){[void]$layout.RowStyles.Add((New-Object Windows.Forms.RowStyle([Windows.Forms.SizeType]::Absolute,$height)))}
[void]$layout.RowStyles.Add((New-Object Windows.Forms.RowStyle([Windows.Forms.SizeType]::Percent,100)))
$form.Controls.Add($layout)
$header=New-Object Windows.Forms.FlowLayoutPanel;$header.Dock='Fill'
$logo=New-Object Windows.Forms.PictureBox;$logo.Size=New-Object Drawing.Size(66,66);$logo.SizeMode='Zoom'
$logoStream=New-Object IO.MemoryStream(,$branding.Logo);$logo.Image=[Drawing.Image]::FromStream($logoStream)
$header.Controls.Add($logo)
$heading=New-Object Windows.Forms.Label;$heading.AutoSize=$true;$heading.Padding=New-Object Windows.Forms.Padding(12,4,0,0)
$heading.Text="HRMIS Server Monitor`r`n$($branding.Lgu) | $($branding.System)";$heading.Font=New-Object Drawing.Font('Segoe UI',13,[Drawing.FontStyle]::Bold);$heading.ForeColor=[Drawing.ColorTranslator]::FromHtml('#0F3D66')
$header.Controls.Add($heading);$layout.Controls.Add($header,0,0)
$overall=New-Object Windows.Forms.Label;$overall.Dock='Fill';$overall.Text='HRMIS SERVER - Checking health...';$overall.Font=New-Object Drawing.Font('Segoe UI',17,[Drawing.FontStyle]::Bold);$layout.Controls.Add($overall,0,1)
$statusGrid=New-Object Windows.Forms.TableLayoutPanel;$statusGrid.Dock='Fill';$statusGrid.ColumnCount=4;$statusGrid.RowCount=2
for($i=0;$i -lt 4;$i++){[void]$statusGrid.ColumnStyles.Add((New-Object Windows.Forms.ColumnStyle([Windows.Forms.SizeType]::Percent,25)))}
for($i=0;$i -lt 2;$i++){[void]$statusGrid.RowStyles.Add((New-Object Windows.Forms.RowStyle([Windows.Forms.SizeType]::Percent,50)))}
$statusLabels=@{};$index=0
foreach($name in @('HRMIS-UAT-App','HRMIS-UAT-Postgres','HRMIS-UAT-Proxy','Readiness','Liveness','Database connectivity','HTTPS proxy')) {
    $label=New-Object Windows.Forms.Label;$label.Dock='Fill';$label.Margin=New-Object Windows.Forms.Padding(4);$label.Padding=New-Object Windows.Forms.Padding(10);$label.BackColor=[Drawing.Color]::White
    $label.Text="$name`r`nChecking...";$label.AccessibleName=$name;$statusLabels[$name]=$label
    $statusGrid.Controls.Add($label,($index%4),[Math]::Floor($index/4));$index++
}
$layout.Controls.Add($statusGrid,0,2)
$metadata=New-Object Windows.Forms.TextBox;$metadata.Multiline=$true;$metadata.ReadOnly=$true;$metadata.BorderStyle='None';$metadata.Dock='Fill';$metadata.BackColor=$form.BackColor;$metadata.Font=New-Object Drawing.Font('Segoe UI',9)
$layout.Controls.Add($metadata,0,3)
$actions=New-Object Windows.Forms.FlowLayoutPanel;$actions.Dock='Fill';$layout.Controls.Add($actions,0,4)
function Add-MonitorButton($Text,[scriptblock]$Action){$button=New-Object Windows.Forms.Button;$button.Text=$Text;$button.AutoSize=$true;$button.Height=34;$button.BackColor=[Drawing.Color]::White;$button.Add_Click($Action);$actions.Controls.Add($button)}
Add-MonitorButton 'Refresh' {Start-MonitorPoll}
Add-MonitorButton 'Open HRMIS' {Start-Process $Url}
Add-MonitorButton 'Copy LAN URL' {[Windows.Forms.Clipboard]::SetText($Url)}
Add-MonitorButton 'Open Log Folder' {if(Test-Path -LiteralPath (Join-Path $Root 'logs')){Invoke-Item -LiteralPath (Join-Path $Root 'logs')}}
Add-MonitorButton 'Open Backup Folder' {if(Test-Path -LiteralPath (Join-Path $Root 'backup')){Invoke-Item -LiteralPath (Join-Path $Root 'backup')}}
$filter=New-Object Windows.Forms.ComboBox;$filter.DropDownStyle='DropDownList';$filter.Width=180;$filter.AccessibleName='Activity filter'
[void]$filter.Items.AddRange(@('All','Activity','Warnings','Errors'));$filter.SelectedIndex=0;$layout.Controls.Add($filter,0,5)
$feed=New-Object Windows.Forms.ListView;$feed.Dock='Fill';$feed.View='Details';$feed.FullRowSelect=$true;$feed.GridLines=$false;$feed.AccessibleName='Sanitized server activity, newest first'
foreach($column in @(@('Time',150),@('User',155),@('Role (current)',165),@('Activity',610))){[void]$feed.Columns.Add($column[0],$column[1])}
$layout.Controls.Add($feed,0,6)
$script:systemEvents=@();$script:auditEvents=@();$script:lastStates=@{};$script:lastBackup='';$script:worker=$null;$script:pending=$null
function Render-MonitorFeed {
    $feed.BeginUpdate();$feed.Items.Clear()
    @($script:systemEvents+$script:auditEvents) | Sort-Object @{Expression='Time';Descending=$true},@{Expression='Id';Descending=$true} | Where-Object {$filter.SelectedItem -eq 'All' -or $_.Level -eq $filter.SelectedItem} | Select-Object -First 200 | ForEach-Object {
        $row=New-Object Windows.Forms.ListViewItem($_.Time.ToLocalTime().ToString('MM-dd HH:mm:ss'))
        [void]$row.SubItems.Add($_.User);[void]$row.SubItems.Add($_.Role);[void]$row.SubItems.Add($_.Message)
        if($_.Level -eq 'Errors'){$row.ForeColor=[Drawing.ColorTranslator]::FromHtml('#C62828')}
        elseif($_.Level -eq 'Warnings'){$row.ForeColor=[Drawing.ColorTranslator]::FromHtml('#854000')}
        [void]$feed.Items.Add($row)
    };$feed.EndUpdate()
}
$filter.Add_SelectedIndexChanged({Render-MonitorFeed})
function Show-MonitorSnapshot($snapshot) {
    if(-not $Preview){$script:hash=$snapshot.JarHash;$script:git=$snapshot.Git;$script:javaVersion=$snapshot.Java}
    $overall.Text='HRMIS SERVER - '+$(if($snapshot.Health -eq 'Healthy'){'RUNNING / HEALTHY'}else{$snapshot.Health.ToUpperInvariant()})
    $overall.ForeColor=[Drawing.ColorTranslator]::FromHtml($(if($snapshot.Health -eq 'Healthy'){'#2E7D32'}elseif($snapshot.Health -eq 'Attention required'){'#854000'}else{'#C62828'}))
    foreach($name in $statusLabels.Keys) {
        $state=$snapshot.States[$name];$statusLabels[$name].Text="$name`r`n$state"
        $good=$state -in @('Running','UP','200');$statusLabels[$name].ForeColor=[Drawing.ColorTranslator]::FromHtml($(if($good){'#2E7D32'}else{'#C62828'}))
        if($script:lastStates[$name] -ne $state) {
            $script:systemEvents+= [pscustomobject]@{Id=[Guid]::NewGuid().ToString();Time=$snapshot.Time;User='System';Role='';Message="$name : $state";Level=$(if($good){'Activity'}else{'Errors'})}
            $script:lastStates[$name]=$state
        }
    }
    if($snapshot.BackupId -and $script:lastBackup -ne $snapshot.BackupId) {
        $script:systemEvents+= [pscustomobject]@{Id=[Guid]::NewGuid().ToString();Time=$snapshot.Time;User='System';Role='';Message='Successful backup manifest observed: '+$snapshot.Backup;Level='Activity'};$script:lastBackup=$snapshot.BackupId
    }
    $script:systemEvents=@($script:systemEvents | Sort-Object Time -Descending | Select-Object -First 100)
    $script:auditEvents=@($snapshot.Events)
    $metadata.Text="Host: $env:COMPUTERNAME   |   LAN: 192.168.1.5   |   URL: $Url`r`nTime: $($snapshot.Time.ToLocalTime().ToString('yyyy-MM-dd HH:mm:ss'))   |   App uptime: $($snapshot.Uptime)   |   Schema: $($snapshot.Schema)`r`nJava: $javaVersion   |   App: $($branding.Version)`r`nGit: $git`r`nActive JAR SHA-256: $hash`r`nLast backup: $($snapshot.Backup)"
    Render-MonitorFeed
}
function Start-MonitorPoll {
    if($script:pending -or $Preview){return}
    $script:worker=[PowerShell]::Create()
    [void]$script:worker.AddScript('param($core,$root,$url) . $core; Get-MonitorSnapshot $root $url').AddArgument((Join-Path $PSScriptRoot 'Monitor.Core.ps1')).AddArgument($Root).AddArgument($Url)
    $script:pending=$script:worker.BeginInvoke()
}
$poll=New-Object Windows.Forms.Timer;$poll.Interval=5000;$poll.Add_Tick({Start-MonitorPoll})
$receive=New-Object Windows.Forms.Timer;$receive.Interval=250
$receive.Add_Tick({
    if($script:pending -and $script:pending.IsCompleted) {
        try {
            $results=$script:worker.EndInvoke($script:pending)
            if($results.Count -gt 0){Show-MonitorSnapshot $results[$results.Count-1]}else{$overall.Text='HRMIS SERVER - Monitor probe unavailable'}
        } catch {$overall.Text='HRMIS SERVER - Monitor probe unavailable'}
        finally{$script:worker.Dispose();$script:worker=$null;$script:pending=$null}
    }
})
$form.Add_Shown({
    if($Preview){
        $states=[ordered]@{};foreach($name in $statusLabels.Keys){$states[$name]=if($name -like 'HRMIS-*'){'Running'}elseif($name -eq 'HTTPS proxy'){'200'}else{'UP'}}
        Show-MonitorSnapshot ([pscustomobject]@{States=$states;Health='Healthy';Events=@([pscustomobject]@{Id='preview';Time=[DateTimeOffset]::Now;User='fictional.employee';Role='EMPLOYEE';Message='Logged in (preview only)';Level='Activity'});Schema='20';Uptime='0.02:14:06';Backup='Preview only';BackupId='';Time=[DateTimeOffset]::Now})
        $overall.Text+=' - PREVIEW ONLY'
        if($PreviewScreenshot){$form.Refresh();$image=New-Object Drawing.Bitmap($form.Width,$form.Height);$form.DrawToBitmap($image,(New-Object Drawing.Rectangle(0,0,$form.Width,$form.Height)));$image.Save($PreviewScreenshot);$image.Dispose();$form.Close()}
    }else{Start-MonitorPoll;$poll.Start();$receive.Start()}
})
$form.Add_FormClosed({$poll.Stop();$receive.Stop();if($script:worker){$script:worker.Stop();$script:worker.Dispose()}})
try{[void]$form.ShowDialog()}finally{$poll.Dispose();$receive.Dispose();$logo.Image.Dispose();$logoStream.Dispose();$form.Dispose()}
