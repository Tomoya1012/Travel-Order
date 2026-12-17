# Deployment preparation and local UAT

Local Windows UAT was installed on 21 September 2026 from `be574a9`; see
[actual local installation and acceptance](LOCAL_UAT_DEPLOYMENT.md). Production
host/domain provisioning remains a later phase; [Oracle handoff](ORACLE_CLOUD_DEPLOYMENT.md)
does not authorize or claim a cloud deployment. The Sprint A notes below describe
the original preparation baseline.

Starting checkpoint `c902ab9`: Milestone 1 verified 804 tests. Host/OS/domain are
not selected. No service manager, container topology, real TLS certificate or
production environment is assumed. No new HR feature or database migration is
introduced. V1-V19 remain unchanged.

## Supported preparation contract

- One Java 21 application instance, PostgreSQL 17, dedicated database and `hrmis`
  schema. PostgreSQL client tools must match the server major version.
- A TLS proxy on the same host/network namespace reaches Java on 127.0.0.1:8080.
  A container/remote-proxy topology needs a deliberate reviewed change; do not
  widen the bind address or proxy trust as a shortcut.
- PowerShell scripts work with Windows PowerShell 5.1 or PowerShell 7; use
  PowerShell 7 on Linux. Host service definitions and scheduling come next session.
  The local Windows rehearsal uses process-scoped RemoteSigned for these locally
  authored scripts, without changing machine policy. On the chosen host, use
  approved signed scripts or the host's approved script-execution policy.
- `prod-release` is a non-web, migration-only startup that validates Hibernate's
  schema then exits. `prod` disables Flyway and connects only as the runtime role.
  Mixing either profile with test/bootstrap/emergency profiles fails before DB
  initialization. Runtime startup rejects unsafe DB ownership/privileges.

## External environment

| Process | Required external variables |
|---|---|
| Both | `DB_URL` (explicit `jdbc:postgresql://.../database`, no embedded credentials), `HRMIS_DB_SCHEMA=hrmis` |
| Release only | `MIGRATION_DB_USERNAME`, `MIGRATION_DB_PASSWORD` |
| Runtime only | `DB_USERNAME`, `DB_PASSWORD` |
| PostgreSQL tools | `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, protected `PGPASSFILE`; set `PGSSLMODE=verify-full` and `PGSSLROOTCERT` for remote DB TLS |

Normal runtime must not inherit migration, bootstrap or emergency credentials.
No values are supplied in versioned files. Use protected service-manager/secret
storage, not command-line passwords. Spring external configuration can supply
these named values; command-line secrets and source-controlled env files are
prohibited by the operating procedure. Missing/unsafe effective production
settings fail with setting names, never their values.

The profiles require secure/HttpOnly/SameSite=Lax cookies, Asia/Manila business
dates, UTC technical timestamps, Hibernate validation, Flyway clean disabled,
health-only actuator exposure and private-safe logging. Do not override them.
The runtime environment must select `prod` explicitly; a base-profile start is
not a production deployment. `ops/Preflight.ps1` checks presence and the artifact
checksum; startup remains the authoritative configuration/privilege check.

## Repeatable release

1. Record exact Git commit and clean-tree status. Preserve the previous compatible
   JAR/checksum and configuration version in protected release storage.
2. Build with the verified Java/Maven toolchain. `mvn clean verify -Pintegration`
   is the full release gate; this preparation sprint uses focused deployment tests.
   Inspect the Boot launcher manifest. Record SHA-256 of the executable JAR.
3. An administrator creates a dedicated database, retaining ownership, then runs
   `ops/database/provision.sql` in it. Set role passwords separately via `\password`
   or secret storage. Do not use the application database superuser for runtime.
   Templates are deliberately one-time provisioning and fail on existing roles.
4. Stop writes. Run the backup procedure and confirm its success/checksum and
   protected off-host copy before a release touching an existing database.
5. In a separate release process/environment, run
   `ops/Preflight.ps1 -Mode Release -Jar <jar>`, then
   `java -jar <jar> --spring.profiles.active=prod-release`.
   Require exit 0 and migration/schema validation success. Never use Flyway clean.
6. As release role, run `psql -X --no-password -f ops/database/runtime-grants.sql`.
   Review this explicit allowlist whenever a later migration adds objects.
7. Remove release secrets. In the runtime service environment run
   `ops/Preflight.ps1 -Mode Runtime -Jar <jar>`, then
   `java -jar <jar> --spring.profiles.active=prod` under an unprivileged OS account.
8. Check local liveness/readiness, then TLS/proxy and `ops/Smoke.ps1` externally.
   Public health responses contain status only. Readiness includes DB reachability;
   startup validates schema and role boundaries. Inspect sanitized logs.
9. Perform the staging-only authenticated smoke checklist. Admit real writes only
   after the host, restore and acceptance gates are signed off.
10. Use [rollback rules](ROLLBACK.md) for failure; do not blindly launch an older JAR.

## Initial administrator and emergency maintenance

Use the existing [account procedure](ACCOUNTS.md) and
[emergency recovery procedure](F02_EMERGENCY_RECOVERY.md), in a separate stopped,
non-web maintenance invocation. Never combine maintenance profiles with `prod`.
Use the runtime DB role, explicit DB settings, `SPRING_DATASOURCE_HIKARI_SCHEMA=hrmis`,
`SPRING_JPA_PROPERTIES_HIBERNATE_DEFAULT_SCHEMA=hrmis`,
`SPRING_FLYWAY_ENABLED=false`, and `--spring.main.web-application-type=none`.
Initial bootstrap only works with an empty user table. Remove setup credentials
afterward and force the initial password change. Emergency material is independently
protected and rotated after use. Restart normally with the clean `prod` environment.

## Health and restart

Poll `/actuator/health/liveness` for process health and `/actuator/health/readiness`
for readiness plus DB reachability. Do not restart repeatedly just because the DB
is temporarily unavailable; liveness intentionally excludes DB. The service manager
must restart crashed processes with backoff and capture nonzero startup exits.
Sessions/throttle windows are in memory; restart requires login and clears throttle
windows, while account lockout/evidence persist in PostgreSQL. Run readiness and a
read-only persistence check after restart.

Monitor backup completion age/checksum, destination and DB free space, and log
storage. Set alert thresholds from measured growth and approved RPO; require action
before storage exhaustion. No host monitoring agent/scheduler is installed here.

## Next session gates

Choose host/OS, domain/DNS, certificate issuer/renewal owner, DB hosting/TLS/network,
service account/manager, secret store, off-failure-domain backup destination and
encryption, retention/RPO/RTO, log retention and monitoring owner. Provision a
production-equivalent staging environment, apply roles/configuration, validate
proxy trust/firewall/TLS, repeat restore onto the chosen platform, exercise staging
workflow/restart/recovery, and record operational sign-off. Cutover remains a later
session; no fictitious production transactions are authorized by this preparation.
