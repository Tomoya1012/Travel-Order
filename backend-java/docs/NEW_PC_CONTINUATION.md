# Development/control PC continuation — 21 September 2026

This checkout is on a development/control PC (classification A), not an authorized
replacement UAT server. No services, listeners, firewall rules, router settings,
DNS records or Oracle resources were changed during this inspection.

## Verified checkout and machine

- Repository: `C:\Users\allen\Documents\New folder (3)\hrmosystem`.
- Branch: `main`; checkpoint: `7de2d87ecf3a56bdd7cc57cd11a5f5c1f3a0aead`.
- Fetch from `https://github.com/Tomoya1012/hrmosystem.git` succeeded; HEAD and
  `origin/main` matched (0 ahead / 0 behind). Working tree was clean before this note.
- All requested UAT, access, issues, release, supervisor, DHCP and Oracle documents
  are present, as are `ops/windows`, `ops/proxy` and `ops/database`.
- The checkpoint contains the LGU deployment corrections, public TLS activation
  record and UAT-001 diagnostics. No `src` or `pom.xml` changes relative to
  `be574a92df4f54f7a187c1600ef2ecd62b03059c` were found.
- Windows 11 Pro, version 10.0.26200; hostname `ALLEN`; session not elevated.
- Active Ethernet: `192.168.100.188/24`, mask `255.255.255.0`, gateway
  `192.168.100.1`. No Wi-Fi adapter was returned; VirtualBox adapters were not present.
- Default Java is 8.0.402. Java 21.0.2 is available under
  `%USERPROFILE%\.jdks\openjdk-21.0.2`. Project requires Java 21.
- Local Maven 3.9.16 currently selects Java 8. PostgreSQL client/server binaries
  report 17.11. These binaries do not establish that a database is running.
- `C:\HRMIS` exists. Its configuration, data, logs and private key material were
  not read or copied. No HRMIS/PostgreSQL Windows services were found. Runtime
  provenance and any non-service processes remain unverified; do not start it.

For a later authorized build, select Java 21 only in that shell, without changing
machine configuration:

```powershell
$env:JAVA_HOME = Join-Path $env:USERPROFILE '.jdks\openjdk-21.0.2'
& "$env:JAVA_HOME\bin\java.exe" -version
& .\.tools\apache-maven-3.9.16\bin\mvn.cmd -version
```

No build or regression run was needed for this inspection/documentation task.
The 804-test baseline and installed UAT evidence remain historical, not rerun here.

## Reconcile when back on the LGU PC

The Git deployment work is available here. Git cannot recover any additional
unpushed commits or uncommitted LGU changes. Completeness requires comparing the
actual LGU checkout and installation later; do not reconstruct missing work from
memory or copy the runtime directory to this PC.

1. On the LGU checkout, record branch, exact HEAD, `git status --short` and
   `git log -5 --oneline`; fetch its configured origin and compare upstream.
2. Preserve dirty files and divergent commits. Review differences before any
   update; do not reset, clean, force-push or overwrite local work.
3. Review intended source/scripts/docs for credentials, keys, dumps, real records
   and private logs. Transfer only reviewed source changes through the approved
   Git process. No automatic commit is authorized.
4. Compare the protected installation manifest, installed tooling and JAR hash
   locally against the release log. The recorded application commit is `be574a9`;
   deployment tooling/docs are now committed as `7de2d87`. Existing references to
   "uncommitted" tooling describe the earlier deployment state. Do not claim the
   installed tooling matches this commit until compared on the LGU host.
5. Record the reconciliation result in the release log without copying private
   installation files. Keep the installed JAR identity separate from tooling identity.

## Optional home-network reproduction — prepared, not executed

Router administration is reported available by the user; login/access and settings
have not been verified. The inspected PC uses Ethernet, so it cannot by itself
demonstrate Wi-Fi-to-Wi-Fi isolation. Confirm two suitable PCs, their network paths
and the user's request to run the test before starting a harmless temporary
listener or using an existing approved service. Use no HRMIS data or credentials.

Record this table privately with only necessary network evidence:

| Evidence | PC A | PC B |
|---|---|---|
| Time and timezone | Pending | Pending |
| IPv4 / prefix / gateway | Pending at test time | Pending |
| Ethernet or Wi-Fi; trusted/guest SSID or VLAN | Pending | Pending |
| Awake, VPN state, selected network route | Pending | Pending |
| Ping to peer | Not run | Not run |
| Approved peer TCP port / result | Not run | Not run |

Inspect endpoints with `Get-NetIPConfiguration` and `Get-NetAdapter`. Once peer IP
and approved listener port are established, use `ping <peer-IP>` and
`Test-NetConnection <peer-IP> -Port <approved-port>` in both directions. Ping
failure alone does not establish isolation; confirm listener, binding, endpoint
firewall, routing and neighbor discovery before attributing a TCP failure.

Inspect router/AP settings named AP Isolation, Client Isolation, Wireless
Isolation, Guest Isolation, Intra-BSS isolation or Layer-2 isolation. Record the
actual SSID/VLAN and current setting without credentials. No change is authorized
by this checklist. If later approved, change only the relevant isolation setting
on the trusted test SSID, record old/new values and repeat the identical tests.
Rollback means restoring that exact prior value and verifying it. Remove only
test resources created for the approved test afterward.

Do not reset the router, change Wi-Fi passwords, add forwarding, alter DHCP ranges
blindly or disable security globally. Home results do not prove the LGU root cause.

## LGU return checklist — ICT/operator steps

UAT-001 remains **open, High**. AP/client isolation is suspected, not confirmed.
The previously recorded server/tester addresses are `192.168.1.5` and
`192.168.1.85`, both /24; recheck rather than assuming they remain assigned.

1. On both awake PCs, run `Get-NetIPConfiguration` and `Get-NetAdapter`; record
   address, mask, gateway, active adapter, VPN and trusted/guest network membership.
2. On the server, inspect (do not reinstall or restart automatically):

   ```powershell
   Get-Service HRMIS-UAT-Postgres,HRMIS-UAT-App,HRMIS-UAT-Proxy
   Get-NetTCPConnection -State Listen |
       Where-Object { $_.LocalPort -in 443,5432,8080 } |
       Select-Object LocalAddress,LocalPort,OwningProcess
   ```

   Require healthy services, HTTPS on the approved LAN binding and app/database
   loopback-only bindings. Inspect existing scoped Caddy firewall rules if needed.
3. ICT obtains authorized router/AP access, confirms SSID/VLAN topology and
   inspects isolation settings. Record the evidence before proposing any change.
   If credentials are unavailable, escalate to the responsible administrator.
4. Test peer reachability and neighbor discovery from both endpoints. Compare
   wireless and wired paths where practical; prefer a wired server. Moving it may
   change IP/MAC and require coordinated reservation/binding/firewall/DNS review;
   do not switch adapters blindly or broaden rules.
5. On the approved tester PC, substitute the verified current server address:

   ```powershell
   $uatServerIp = '192.168.1.5' # Use only if confirmed in step 1.
   ping $uatServerIp
   Get-NetNeighbor -AddressFamily IPv4 |
       Where-Object { $_.IPAddress -eq $uatServerIp }
   Test-NetConnection $uatServerIp -Port 443
   Test-NetConnection $uatServerIp -Port 5432
   Test-NetConnection $uatServerIp -Port 8080
   Resolve-DnsName uat-hrmis.andapangasinan.com
   ```

   Require TCP443 success and TCP5432/8080 failure, alongside server-side binding
   checks. If all ports fail, that does not establish selective port protection.
6. The ordinary tester opens **https://uat-hrmis.andapangasinan.com/** in their
   normal browser. Require no certificate warning and a loaded login page. No
   certificate bypass, hosts edit or manual trust installation is a tester step.
7. Record date/time, browser/version, port results and browser retest in
   [UAT_ISSUES.md](UAT_ISSUES.md). Close UAT-001 only after its actual resolution
   and successful second-PC retest. Change application code only if evidence
   demonstrates an application defect.
8. Start [human UAT](HUMAN_UAT.md) only after LAN access is stable. Fix and human
   retest Blocker/High issues, then obtain explicit supervisor approval.

Oracle remains frozen. Preserve `www.andapangasinan.com` on Wix and the reserved
future `hrmis.andapangasinan.com`; no DNS change is part of this continuation.
