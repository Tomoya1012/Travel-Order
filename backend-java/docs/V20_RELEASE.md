# V20 LAN UAT release

Verification completed on 23 September 2026 against source checkpoint `06c2684`
plus the three test-fixture corrections in this checkout. The prior full run
completed with seven stale-expectation failures in three integration classes.
Only those classes were rerun: 57 tests passed. No production code or migration
changes were needed; no real production regression was found.

Final aggregate: **297 unit/MVC + 556 PostgreSQL/integration = 853 tests**,
zero failures, errors or skips; **49 above the prior 804 baseline**. The aggregate
uses the retained full-run reports with the three corrected class reports replaced
by their successful focused results. The 63-test approving-authority class and
timezone checks were retained without rerunning. Fresh V1–V20 and populated
V19–V20 checks passed, including unchanged historical paid deductions, signed
evidence and stored Form 6 bytes/hashes.

The disposable database was removed and the repository-local PostgreSQL cluster
on `127.0.0.1:55432` stopped. This verification did not access or modify active
`C:\HRMIS` databases/services or Oracle. Original full-run, focused rerun and final
build logs remain ignored under `.tools`; XML reports remain under `target`.

Final executable artifact: `target/hrmis-0.0.1-SNAPSHOT.jar`. The single final
Java 21 package build succeeded with tests skipped after verification. The Spring
Boot launcher and Flyway V20 migration are included. SHA-256:

`4D17030D522FCF57D0F1BCE3F41DB61EE41CA68E5B2E890F6BEFF7F755171A49`

Ready for the designated LAN-UAT deployment and human acceptance checks below;
no deployment was performed. No verification blocker remains. Mayor-own-leave
continues to fail closed pending an authority policy, and the existing 30-day
accountability-clearance restriction remains. This office checkout is a development
environment; no installation or database on another host is authorized here.

## Redeploy on the designated existing LAN UAT host

Run these steps only after confirming the target host and approving its maintenance
window. Use Administrator PowerShell there. Keep its PostgreSQL, proxy, TLS, DNS,
firewall and private configuration intact. Do not run the initialization/service
installation scripts for this update.

1. Transfer the verified JAR to `C:\HRMIS\staging\v20\hrmis.jar` and this release's
   `ops/database/verify.sql` to `C:\HRMIS\staging\v20\verify.sql`. Transfer the
   reviewed source/release record separately. Verify the JAR SHA-256 against the
   final value below before stopping the application.
2. Confirm the existing release configuration targets the intended `hrmis_uat`
   database/schema and the protected `database-tools.pgpass` is available to the
   operator. Do not print credentials. Set `$backupDestination` to an existing
   protected backup folder outside the database failure domain.
3. Stop application writes and back up **using the host's existing V19 verification
   script**, before installing the V20-only verification SQL:

   ```powershell
   $ErrorActionPreference = 'Stop'
   Stop-Service HRMIS-UAT-App
   $env:PGHOST = '127.0.0.1'
   $env:PGPORT = '5432'
   $env:PGDATABASE = 'hrmis_uat'
   $env:PGUSER = 'hrmis_release'
   $env:PGPASSFILE = 'C:\HRMIS\config\database-tools.pgpass'
   Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
   & C:\HRMIS\ops\Backup.ps1 -PgBin C:\HRMIS\runtime\postgres\bin `
       -Destination $backupDestination -RetentionDays 7 -WritesStopped
   ```

   Require backup success and retain its manifest/hash/checks. Archive the current
   JAR, deployment manifest and old `ops/database/verify.sql` in a new protected,
   timestamped release directory. Never overwrite the prior archive.
4. Run the new JAR's non-web release profile using the existing private release
   configuration. This performs Flyway migration and schema validation:

   ```powershell
   & C:\HRMIS\runtime\java\bin\java.exe -jar C:\HRMIS\staging\v20\hrmis.jar `
       --spring.profiles.active=prod-release `
       --spring.config.additional-location=file:C:/HRMIS/config/release.properties `
       *> C:\HRMIS\logs\v20-release.log
   if ($LASTEXITCODE -ne 0) { throw 'Migration failed; keep application stopped and inspect protected release log.' }
   & C:\HRMIS\runtime\postgres\bin\psql.exe -X --no-password -v ON_ERROR_STOP=1 `
       -f C:\HRMIS\ops\database\runtime-grants.sql
   if ($LASTEXITCODE -ne 0) { throw 'Runtime grants failed.' }
   & C:\HRMIS\runtime\postgres\bin\psql.exe -X --no-password -v ON_ERROR_STOP=1 `
       -f C:\HRMIS\staging\v20\verify.sql *> C:\HRMIS\logs\v20-integrity.log
   if ($LASTEXITCODE -ne 0) { throw 'V20 integrity verification failed.' }
   ```

5. After success, copy the staged JAR over `C:\HRMIS\app\hrmis.jar` and staged
   verification SQL over `C:\HRMIS\ops\database\verify.sql`. Recheck the installed
   JAR hash. Update the existing deployment manifest with the new JAR hash,
   migration `20`, source checkpoint and deployment time; preserve other fields.
   Start **only** `HRMIS-UAT-App`.
6. Require HTTP 200 and status `UP` from both local endpoints:
   `http://127.0.0.1:8080/actuator/health/liveness` and
   `http://127.0.0.1:8080/actuator/health/readiness`. Confirm PostgreSQL and app remain
   loopback-only. From a second approved LAN device, open the host's existing
   HTTPS URL with normal certificate validation and confirm the login page.
7. Human UAT with fictional accounts: ordinary VL/SL through Head→Mayor→HR; Head's
   own leave directly to Mayor; paid/unpaid allocation; duplicate finalization;
   commutation/abroad; supporting-document review; unchanged historical Form 6.
   Mayor-own-leave must remain blocked. Record results before accepting the release.

## Rollback boundary

If migration fails, keep writes stopped and inspect Flyway status before taking
action. If V20 committed, do not run an old JAR against the upgraded schema as an
assumed rollback. Use the approved controlled restore procedure with the paired
pre-upgrade backup and archived JAR/configuration, then verify fingerprints and
health before reopening access. No restore or runtime changes were performed as
part of office-PC verification.
