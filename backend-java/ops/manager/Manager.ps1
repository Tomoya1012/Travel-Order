param([string]$Root=(Join-Path $env:ProgramData 'HRMIS'))
$ErrorActionPreference='Stop'
. "$PSScriptRoot/Manager.Core.ps1"
. "$PSScriptRoot/Monitor.Core.ps1"
Add-Type -AssemblyName System.Windows.Forms,System.Drawing
[Windows.Forms.Application]::EnableVisualStyles()
$form=[Windows.Forms.Form]::new();$form.Text='HRMIS Server Manager';$form.Size=[Drawing.Size]::new(950,740);$form.MinimumSize=[Drawing.Size]::new(800,650)
$form.StartPosition='CenterScreen';$form.BackColor=[Drawing.Color]::White;$form.Font=[Drawing.Font]::new('Segoe UI',11)
$layout=[Windows.Forms.FlowLayoutPanel]::new();$layout.Dock='Fill';$layout.FlowDirection='TopDown';$layout.WrapContents=$false;$layout.AutoScroll=$true;$layout.Padding=[Windows.Forms.Padding]::new(24);$form.Controls.Add($layout)
function Label($text,$size){$l=[Windows.Forms.Label]::new();$l.Text=$text;$l.AutoSize=$true;$l.MaximumSize=[Drawing.Size]::new(850,0);$l.Font=[Drawing.Font]::new('Segoe UI',$size);$l.Margin=[Windows.Forms.Padding]::new(0,8,0,8);$layout.Controls.Add($l);return $l}
$title=Label 'HRMIS SERVER' 26
$demo=Label 'DEMONSTRATION / UAT DATA' 10
$state=Label 'Checking installation...' 22
$urlLabel=Label '' 16
$hostLabel=Label "Host PC: $env:COMPUTERNAME" 11
$buttons=[Windows.Forms.FlowLayoutPanel]::new();$buttons.AutoSize=$true;$buttons.MaximumSize=[Drawing.Size]::new(850,0);$layout.Controls.Add($buttons)
function Button($text,[scriptblock]$action){$b=[Windows.Forms.Button]::new();$b.Text=$text;$b.AutoSize=$true;$b.Height=46;$b.Padding=[Windows.Forms.Padding]::new(8);$b.Add_Click($action);$buttons.Controls.Add($b);return $b}
$details=[Windows.Forms.TextBox]::new();$details.Multiline=$true;$details.ReadOnly=$true;$details.Width=840;$details.Height=110;$details.ScrollBars='Vertical';$layout.Controls.Add($details)
$tabs=[Windows.Forms.TabControl]::new();$tabs.Size=[Drawing.Size]::new(840,260);$layout.Controls.Add($tabs)
$lists=@{}
foreach($name in @('Activity','Warnings','Errors')){$tab=[Windows.Forms.TabPage]::new($name);$list=[Windows.Forms.ListBox]::new();$list.Dock='Fill';$tab.Controls.Add($list);$tabs.TabPages.Add($tab);$lists[$name]=$list}
$script:worker=$null;$script:pending=$null;$script:mode='';$script:url='';$script:installed=$false
function Begin-Work([string]$mode){
    if($script:pending){return}
    if($mode -eq 'Stop' -and [Windows.Forms.MessageBox]::Show('Stop HRMIS for everyone on this LAN? Data will be kept.','Stop Server','YesNo','Warning') -ne 'Yes'){return}
    $state.Text=if($mode -eq 'Probe'){'Checking health...'}elseif($mode -eq 'Setup'){'SETTING UP...'}else{$mode.ToUpperInvariant()+'ING...'}
    foreach($b in $buttons.Controls){$b.Enabled=$false}
    $script:mode=$mode;$script:worker=[PowerShell]::Create()
    [void]$script:worker.AddScript('param($folder,$root,$action) & (Join-Path $folder "Manager.Worker.ps1") -Root $root -Action $action').AddArgument($PSScriptRoot).AddArgument($Root).AddArgument($mode)
    $script:pending=$script:worker.BeginInvoke()
}
$start=Button 'START SERVER' {Begin-Work $(if($script:installed){'Start'}else{'Setup'})}
$open=Button 'OPEN HRMIS' {if($script:url){Start-Process $script:url}}
$stop=Button 'STOP SERVER' {Begin-Work 'Stop'}
$restart=Button 'RESTART SERVER' {Begin-Work 'Restart'}
$refresh=Button 'Refresh' {Begin-Work 'Probe'}
$copy=Button 'Copy Employee URL' {if($script:url){[Windows.Forms.Clipboard]::SetText($script:url)}}
$export=Button 'Client Certificate Setup' {
    $save=[Windows.Forms.SaveFileDialog]::new();$save.Filter='Public certificate (*.cer)|*.cer';$save.FileName='HRMIS-demo-public-root.cer'
    try {if($save.ShowDialog() -eq 'OK'){Export-HrmisPublicCertificate (Join-Path $Root 'data/caddy/pki/authorities/local/root.crt') $save.FileName;[void][Windows.Forms.MessageBox]::Show('Public certificate exported. Give it only to approved demonstration clients. Client trust instructions are in README-CLIENTS.txt.','Certificate exported')}}catch{[void][Windows.Forms.MessageBox]::Show('Certificate is not available yet. Start the server first.')}finally{$save.Dispose()}
}
$backup=Button 'Open Backup Folder' {if(Test-Path (Join-Path $Root 'backup')){Invoke-Item (Join-Path $Root 'backup')}}
$logs=Button 'Open Logs' {if(Test-Path (Join-Path $Root 'logs')){Invoke-Item (Join-Path $Root 'logs')}}
$timer=[Windows.Forms.Timer]::new();$timer.Interval=300
$timer.Add_Tick({
    if($script:pending -and $script:pending.IsCompleted){
        try{
            $result=@($script:worker.EndInvoke($script:pending))
            if($script:worker.HadErrors -or $result.Count -eq 0){throw 'Operation failed'}
            $s=$result[-1];$script:installed=$s.Installed;$script:url=$s.Url
            $state.Text=$s.State;$state.ForeColor=if($s.State -eq 'READY'){[Drawing.Color]::DarkGreen}else{[Drawing.Color]::DarkOrange}
            $urlLabel.Text=if($s.Url){'Employees can open: '+$s.Url}else{'Click START SERVER for first-time setup.'}
            $details.Text=$s.Details
            foreach($list in $lists.Values){$list.Items.Clear()}
            foreach($e in @($s.Events)) {if($null -ne $e -and $lists.ContainsKey($e.Level)){[void]$lists[$e.Level].Items.Add($e.Time.ToLocalTime().ToString('HH:mm')+'  '+$e.User+'  '+$e.Message)}}
        }catch{$state.Text='ATTENTION REQUIRED';$details.Text='The operation could not complete. Check Details with your IT administrator. No data was deleted.';[void]$lists['Errors'].Items.Add('Server operation failed. No raw diagnostic data is displayed.')}
        finally{$script:worker.Dispose();$script:worker=$null;$script:pending=$null;foreach($b in $buttons.Controls){$b.Enabled=$true};$stop.Enabled=$script:installed;$restart.Enabled=$script:installed;$open.Enabled=[bool]$script:url;$export.Enabled=$script:installed}
    }
})
$poll=[Windows.Forms.Timer]::new();$poll.Interval=10000;$poll.Add_Tick({if(-not $script:pending){Begin-Work 'Probe'}})
$form.Add_Shown({$timer.Start();$poll.Start();Begin-Work 'Probe'})
$form.Add_FormClosing({param($sender,$event) if($script:pending -and $script:mode -ne 'Probe'){$event.Cancel=$true;[void][Windows.Forms.MessageBox]::Show('Please wait for the server operation to finish.')}})
try{[void]$form.ShowDialog()}finally{$timer.Dispose();$poll.Dispose();if($script:worker){$script:worker.Stop();$script:worker.Dispose()};$form.Dispose()}
