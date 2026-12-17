Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
function Get-PgTool([string]$Directory,[string]$Name) {
    $suffix=if($env:OS -eq 'Windows_NT'){'.exe'}else{''}
    return (Join-Path $Directory ($Name+$suffix))
}
function Assert-PgEnvironment {
    foreach($name in @('PGHOST','PGPORT','PGDATABASE','PGUSER','PGPASSFILE')) {
        if([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name))){throw "Required external setting missing: $name"}
    }
    if(-not (Test-Path -LiteralPath $env:PGPASSFILE -PathType Leaf)){throw 'Protected PGPASSFILE does not exist.'}
    if($env:PGPASSWORD){throw 'Use a protected PGPASSFILE, not PGPASSWORD.'}
}
function Assert-NativeSuccess([string]$Operation) {if($LASTEXITCODE -ne 0){throw "$Operation failed (exit $LASTEXITCODE)."}}
