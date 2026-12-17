# HOME-UAT release â€” 21 September 2026

This PC is now authorized as a home LAN UAT host, superseding the development-only
classification in NEW_PC_CONTINUATION.md. Oracle remains frozen.

## Home internal HTTPS operational; public TLS deferred

- Source: `main`, `7de2d87ecf3a56bdd7cc57cd11a5f5c1f3a0aead`.
- Application source, migrations and pom.xml match HEAD. Deployment script/docs changes are separate.
- Java and Maven both used Java 21.0.2; Maven 3.9.16.
- Build completed: `2026-09-21T20:00:09+08:00` (`12:00:09Z`).
- Artifact: `target/hrmis-0.0.1-SNAPSHOT.jar`, executable Spring Boot JAR.
- Canonical HOME-UAT SHA-256:
  `BC82BD0CE61141B9FF793B032BC1C7E6D189A7CB87F5F954B38E97F9561D2D96`.
- `ProductionEnvironmentTest`: 24 passed, 0 failures, 0 errors, 0 skipped.
- Maven package: BUILD SUCCESS. Full historical 804-test suite was not rerun.
- Build log remains in ignored `.tools/home-uat-build.log`; no binaries/logs committed.

Initial inspection found only the maintenance database in the existing cluster.
The user subsequently explicitly authorized the one local UAT database. Exactly
`hrmis_uat` was created in `C:\HRMIS\data\postgres`, with `hrmis_release` and
`hrmis_runtime`. V1â€“V19 migration and schema validation passed; runtime grants
were applied. Runtime login confirms V19 success and no schema CREATE privilege
or release-role membership. Both application roles lack superuser, CREATEDB and
CREATEROLE. No new cluster, second UAT, restore or production database was created.

The old JAR and manifest were preserved in
`C:\HRMIS\app\archive\home-uat-before-20260921`; old JAR SHA-256:
`700FB73E641AFE073F773FA363FF29A1CBD41CE56512B389EADEC569E5D76577`.
The installed `C:\HRMIS\app\hrmis.jar` matches the new canonical hash above.
The deployment manifest records HOME-UAT-20260921, source commit and build time.

A fictional `uat.admin` account was bootstrapped only after verifying zero accounts.
Credentials remain in protected `C:\HRMIS\config\uat-accounts.json`, never Git.
No official employee data was imported. Functional role workflow testing is pending.

The user ran the reviewed installer in Administrator PowerShell. Independent
inspection confirms all three services Running/Automatic: PostgreSQL NetworkService,
app/proxy LocalService. Local service XML was corrected to domain/user syntax;
temporary processes were replaced by services. Readiness/liveness each return
HTTP 200 with exactly `{"status":"UP"}` after this transition.

The enabled Public-profile allow rule is TCP443, Caddy executable only, local
`192.168.100.188`, remote `192.168.100.0/24`. Listener inspection confirms 8080
and 5432 only on 127.0.0.1; Caddy443 on the home IP and loopback. Second-device
reachability has not been tested. No router configuration was changed.

## Home functional UAT — internal HTTPS selected

The user deferred Wix A/TXT publication and public TLS until office access returns.
Use **https://192.168.100.188/** now. Public DNS is not a home UAT blocker; it was
not changed. The existing home internal CA was retained. Only its public DER
certificate was exported to `C:\HRMIS\public\HRMIS-HOME-UAT-root.cer`.

The user restarted only the proxy after validated removal of the HTTP redirect
block. Listener inspection confirms no TCP80 listener, Caddy443 on the home IP
and loopback, and Java8080/PostgreSQL5432 loopback-only. All services remain
Running with the intended identities; the subnet-only TCP443 firewall is unchanged.

The existing operator smoke ran against the single `hrmis_uat` database with an
explicit CA trust anchor and normal HTTPS hostname validation. It passed:

- HTTPS login, Secure/HttpOnly/SameSite cookies, security headers, status-only
  readiness/liveness, anonymous restrictions and V19.
- Fictional role provisioning/password changes, master data, routing and balances.
- Draft/edit/preview/sign/submit, Head recommendation, Mayor approval, supporting
  upload/download/HR review, HR finalization and duplicate-finalization rejection.
- Exactly one deduction, identical repeated stored Form 6, history/audit,
  unsupported-case blocking and logout.

Fictional finalized application: `fc3cf820-0453-4408-bb50-23e8322786f1`.
The read-only HTTPS/evidence smoke passed again after proxy restart, confirming
exactly one deduction and unchanged stored PDF. No additional database was used.
The earlier curl/Schannel revocation error was not bypassed; the Java smoke verified
TLS using the explicit approved CA and normal hostname checking.

Functional UAT can proceed on devices that trust this CA. Android was selected as
the second test device; its actual browser/port result remains pending. See
[HOME_UAT_ACCESS.md](HOME_UAT_ACCESS.md) for the exported certificate fingerprint,
one-time trust instructions and private credential locations. Human role acceptance
is not inferred from the automated smoke. LGU UAT-001 remains separate and open.

The host DHCP reservation and router isolation remain unverified. No router or
Oracle change occurred. Certificate trust is restricted to personally approved
test devices; private CA keys remain on the host.

## Deferred public TLS and tooling

The last public A lookup returned `192.168.1.5`. A fresh DNS-01 order was prepared
for the UAT hostname but not completed/published; its authorization expires
`2026-09-28T12:05:01Z`. Recheck the intended serving host/IP and refresh the order
if necessary at the office; do not publish stale records automatically.

Posh-ACME v4.34.0 came from its official GitHub archive, SHA-256
`BE7A7C53BD30C1044E6C053970C5A82BC2904CD6E12F61E2CE5E3CA681023795`.
TLS staging now reads the validated LAN address from deployment metadata instead
of hardcoding the LGU IP. No business logic or migrations changed. PowerShell
syntax and whitespace checks passed; no full regression rerun or automatic commit.
