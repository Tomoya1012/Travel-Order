# Local LGU UAT installation — 21 September 2026

Public-trust tester URL is now **https://uat-hrmis.andapangasinan.com/**.
DNS-01 issuance, proxy-only restart and hostname HTTPS checks passed; see
[current TLS/access evidence](UAT_ACCESS.md). The original IP/internal-CA setup
below remains available for technical compatibility, not the normal tester URL.

Fictional UAT only. The installed application passed the HTTPS workflow and
backup/restore checks below. All three automatic Windows services are running;
the approved firewall rule is installed and verified. Second-PC acceptance remains
pending at the user's request. No reboot,
public DNS change or Oracle deployment was performed.

## Installed release

| Item | Value |
|---|---|
| Source checkpoint | `be574a92df4f54f7a187c1600ef2ecd62b03059c` |
| Application | `C:\HRMIS\app\hrmis.jar` |
| SHA-256 | `69922677900DB40EDB129A474F6177C4D6081BFFB3CC0A705BBB9B627DA3B4E0` |
| Prepared UTC | `2026-09-21T01:32:54.8931305Z` |
| Java / PostgreSQL | 21.0.12.1 / 17.11 |
| Schema | `hrmis_uat`, schema `hrmis`, fresh V1–V19 migrated |
| Proxy / service wrapper | Caddy 2.11.4 / WinSW 2.12.0 |
| URL | **https://192.168.1.5/** |
| Host network | Wi-Fi `192.168.1.5/24`, Windows **Public**, explicitly approved |

Deployment tooling changed after the checkpoint; application source and migration
files did not. `C:\HRMIS\deployment.json` records installation provenance.
The previous handoff's `192.168.100.188` is not this PC's current address.
DHCP reservation is preferred but not configured. Before each tester session,
check the address. An address change requires reviewed proxy/certificate/firewall
updates; do not change router settings or broaden bindings as a shortcut.

## Process and database boundaries

Java runs from the installed directory as a Windows service, independent of the
IDE, on `127.0.0.1:8080`. PostgreSQL is dedicated to UAT and listens only on
`127.0.0.1:5432`. Caddy listens on the approved IP and loopback. Only HTTPS is
intended to be reachable from the LAN; its local HTTP listener has no requested
LAN firewall allowance. Forwarded headers are overwritten by Caddy; Java trusts
only the loopback proxy.

The DBA owns the database; `hrmis_release` owns/migrates the schema;
`hrmis_runtime` serves requests without ownership or administrative privileges.
Both runtime `ALTER` and `DROP` probes returned SQLSTATE `42501` and were rolled
back. Runtime startup passed its privilege-boundary checks. HBA permits only
the three named identities on IPv4 loopback with SCRAM authentication.

Business time is validated by the application as `Asia/Manila`. The Windows host
reports `Singapore Standard Time` (UTC+08:00); PostgreSQL technical timestamps use
UTC. No machine timezone setting was changed.

Configuration, credentials, local CA private keys and fixture-account credentials
stay under the protected installation. Never copy `config`, `data/caddy`, logs,
backup data or generated documents into the repository or bug reports.
The operator retrieves test credentials privately from `config/uat-smoke.properties`;
distribute only the assigned role's credentials through an approved private channel.

## Administrator installation and completed repair

The administrator completed this command in an **Administrator PowerShell** window:

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File C:\HRMIS\ops\windows\Install-UatServices.ps1 -ApprovedSubnet 192.168.1.0/24 -NetworkProfile Public
Get-Service HRMIS-UAT-Postgres,HRMIS-UAT-App,HRMIS-UAT-Proxy
```

The installer checks the JAR hash, stops only the recorded installed processes,
sets service-account ACLs, and installs three automatic services. PostgreSQL uses
NetworkService; app/proxy use LocalService. Release/DBA secret files are not
granted to the app service. Runtime and wrapper logs are under `C:\HRMIS\logs`.
No machine execution-policy change is needed. Ports already bound successfully
without elevation; service registration, service ACLs and firewall changes need
administrator rights. LocalMachine certificate trust also requires administrator
rights if that trust scope is chosen.

The rule is exactly: inbound TCP 443, Public profile, local `192.168.1.5`, remote
`192.168.1.0/24`, program `C:\HRMIS\runtime\caddy\caddy.exe`.
Inspect it after installation:

```powershell
$rule = Get-NetFirewallRule -DisplayName 'HRMIS UAT LAN HTTPS'
$rule | Format-List Enabled,Direction,Action,Profile
$rule | Get-NetFirewallPortFilter
$rule | Get-NetFirewallAddressFilter
$rule | Get-NetFirewallApplicationFilter
```

Remove only this rule, if access must be withdrawn:

```powershell
Remove-NetFirewallRule -DisplayName 'HRMIS UAT LAN HTTPS'
```

After installation, use controlled service operations (administrator):

```powershell
Stop-Service HRMIS-UAT-Proxy
Stop-Service HRMIS-UAT-App
# For a database restart only, stop/start PostgreSQL while app writes are stopped.
Restart-Service HRMIS-UAT-Postgres
Start-Service HRMIS-UAT-App
Start-Service HRMIS-UAT-Proxy
```

Automatic startup and wrapper restart policies are configured. Service startup and
controlled app/proxy restart passed; a reboot/failure-recovery test was not performed.
Do not rerun the fresh installer over existing services.
For a partial installer failure, inspect existing services/ACLs/rule before repair.

The initial WinSW template used `username`, which WinSW 2.12 ignored, installing
app/proxy as LocalSystem. The template now uses the documented `domain`/`user`
elements, and installation checks the resulting identity before starting services.
The administrator ran `Repair-UatServiceIdentity.ps1`; independent inspection
confirmed app/proxy Running as `NT AUTHORITY\LocalService`, PostgreSQL Running as
`NT AUTHORITY\NetworkService`, all automatic. HTTPS and unchanged PDF/deduction
checks passed after repair/restart. No further administrator action is outstanding
for this installation. See the [WinSW 2.12 account syntax](https://github.com/winsw/winsw/blob/v2.12.0/doc/xmlConfigFile.md#service-account).

## ICT-only internal-CA fallback: certificate and connectivity acceptance

The current rollout selects public DNS-01 UAT TLS; see [UAT_ACCESS.md](UAT_ACCESS.md).
The steps below are for ICT only if the internal-CA fallback is chosen. They are
not instructions for ordinary testers, who must only open the URL and log in.

Transfer **only** `C:\HRMIS\public\HRMIS-UAT-root.cer` through an approved channel.
Expected SHA-256 of this DER certificate:

`50A794D58FC44F24E434B7926336206D370FF3A42CB7C58C5B7B7FF44CEA2804`

On the tester PC, compare the file hash before trusting it:

```powershell
Get-FileHash .\HRMIS-UAT-root.cer -Algorithm SHA256
Import-Certificate -FilePath .\HRMIS-UAT-root.cer -CertStoreLocation Cert:\CurrentUser\Root
Test-NetConnection 192.168.1.5 -Port 443
Test-NetConnection 192.168.1.5 -Port 5432
Test-NetConnection 192.168.1.5 -Port 8080
```

Require 443 success, 5432/8080 failure, then open the HTTPS URL in an approved
browser. Require no certificate warning, login page loading and anonymous
`/employees` access redirecting to login. Record browser, date/time and results.
Do not bypass a certificate warning. No hosts-file change is needed: this certificate
uses the IP address. Browser trust policies may require administrator-managed trust.
Local CA trust is not public trust; remove this specific CA from test clients when
UAT ends. Never distribute `root.key` or `intermediate.key`.

## Completed evidence

- 24 `ProductionEnvironmentTest` tests passed, zero failures/errors/skips; executable
  JAR package succeeded. The prior 804-test milestone remains historical evidence;
  the entire suite was not rerun for deployment-only changes.
- CA-validated HTTPS with normal hostname verification; Secure/HttpOnly/SameSite
  session cookies; HSTS/CSP/frame protections; status-only readiness/liveness.
- Real HTTPS forms exercised forced password changes, draft/edit/preview/sign/
  submit, Head recommendation, Mayor approval, supporting-file access/review,
  HR finalization, one deduction, identical repeated PDF retrieval, history/audit,
  unsupported-case blocking and logout. All records are fictional.
- Process restart and the administrator's subsequent app/proxy service repair/restart
  preserved the same finalized application, one deduction and PDF hash.
- Installed backup restored to `hrmis_uat_restore_20260921015136`; all-table
  evidence fingerprints matched. The installed JAR reached readiness against that
  replacement on loopback port 8081, then stopped; primary HTTPS resumed and passed
  the read-only evidence check. See [backup/restore](BACKUP_RESTORE.md).

Repeat the non-destructive installed evidence check from an authorized operator
shell after service installation:

```powershell
& C:\HRMIS\runtime\java\bin\java.exe -cp C:\HRMIS\runtime\postgres-jdbc.jar C:\HRMIS\ops\windows\LocalUatSmoke.java C:\HRMIS --read-only
```

This authenticates and reads existing evidence; normal login/session audit effects
can occur. Do not rerun the initial fixture-generating smoke. The restore rehearsal
script is scoped to temporary-process mode, not an unattended production backup job.

The second-PC tester explicitly deferred connectivity/certificate-trust checks;
on-host HTTPS cannot establish cross-PC LAN acceptance. Human UAT starts after that check:
[tester checklist](HUMAN_UAT.md). Production is a later gate; see
[Oracle handoff](ORACLE_CLOUD_DEPLOYMENT.md).
