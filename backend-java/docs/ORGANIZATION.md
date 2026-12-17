# Organization maintenance and authentication

Employee maintenance has since been added; see [EMPLOYEES.md](EMPLOYEES.md)
for current personnel access, fields, schema changes, and verification.
See [ACCOUNTS.md](ACCOUNTS.md) for account provisioning and assisted recovery.

The second module implements department and position maintenance from the
[requirements](../readme.md), with authenticated administrator access before
enabling those screens. Employees, account administration screens, signing
authority management, and leave applications remain subsequent modules.

## Behavior

Sign in at `/login` using an explicitly provisioned database account. The home
page links administrators to `/admin/departments` and `/admin/positions`.
Administrators can list, create, edit, deactivate, and reactivate records.
Deactivation preserves existing employee and signing-authority references.
Position titles may repeat. Department codes remain unique and case-sensitive;
form values have surrounding whitespace removed.

Only `SYSTEM_ADMIN` can use these routes or invoke their services. Other roles
do not imply organization administration, and administrator access does not
grant any signing authority. Forms bind validated DTOs, not JPA entities.
Invalid forms return 400, missing records return 404, and duplicate codes or
stale edits return 409 with a readable error. Reload the saved version before
reapplying an edit that conflicted with another administrator's changes.

## First administrator and local startup

Follow [foundation setup](FOUNDATION.md#build-and-run-on-windows) to configure
Java 21 and PostgreSQL. Provide `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` using
environment variables. Build with `./mvnw.cmd verify`; if using the workspace's
portable tools, set `JAVA_HOME` and `MAVEN_USER_HOME` as shown there.

On an empty user account table, run this one-time command in PowerShell:

```powershell
$env:HRMIS_BOOTSTRAP_USERNAME = Read-Host 'Initial administrator username'
$env:HRMIS_BOOTSTRAP_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Initial administrator password' -AsSecureString)).Password
try {
    & "$env:JAVA_HOME/bin/java.exe" -jar target/hrmis-0.0.1-SNAPSHOT.jar --spring.profiles.active=bootstrap-admin
    if ($LASTEXITCODE -ne 0) { throw 'Administrator setup failed; inspect the error above.' }
} finally {
    Remove-Item Env:HRMIS_BOOTSTRAP_USERNAME, Env:HRMIS_BOOTSTRAP_PASSWORD -ErrorAction SilentlyContinue
}
```

This profile runs without an HTTP server, creates one enabled account with only
`SYSTEM_ADMIN`, records the account and role assignment in the audit history,
and exits. It creates no employee or signing authority. A database table lock
serializes concurrent bootstrap attempts. The command refuses a nonempty user
table and never overwrites existing passwords or role assignments. Normal
startup does not create any accounts.

Bootstrap usernames must be 3–100 ASCII letters, digits, dots, underscores, or
hyphens, starting with a letter or digit. Passwords must contain at least 15
characters and at most 72 UTF-8 bytes, matching the configured bcrypt limit.
The encoded password includes the Spring Security `{bcrypt}` prefix.

Start the browser application separately:

```powershell
& "$env:JAVA_HOME/bin/java.exe" -jar target/hrmis-0.0.1-SNAPSHOT.jar --spring.profiles.active=local
```

Open `http://127.0.0.1:8080/login`. The `local` profile permits cookies over
loopback HTTP; the default profile uses secure cookies for HTTPS deployments.

## Authentication and audit

Username lookup is exact and case-sensitive, preserving the foundation's
database uniqueness policy. Disabled and locked accounts cannot log in.
Each login transaction locks the account row while checking credentials and
updating the failure counter. Failed attempts commit before authentication is
rejected, so a rollback cannot erase lockout progress. A successful login
resets failures and records `last_login_at`.

`hrmis.security.maximum-failed-login-attempts` defaults to 5 and accepts 1–100.
Reaching the threshold persistently locks the account. Account unlocking and
password recovery screens belong to the account administration module; this
release has no self-service recovery. Unknown, disabled, locked, and incorrect
credentials receive the same browser error. Authentication uses server sessions,
rotates the session identifier on login, retains CSRF protection, and uses POST
for logout. Each authenticated request rechecks the account and its current
roles; disabling or locking an account, changing its username, or changing its
role assignments invalidates an existing session on its next request.
Health and local style assets are public. Unimplemented routes
remain denied; authenticated callers receive 403.

The append-only `audit_logs` table records login success/failure, account lockout,
bootstrap/role assignment, and organization changes. Organization writes and
their before/after audit snapshots share one transaction. Audit failure rolls
back the data change. Events include the account ID where known, database
timestamp, and request address/user agent when a request is available.
Passwords, submitted credentials, and session tokens are never event data.
Ordinary UPDATE/DELETE/TRUNCATE operations on audit records are rejected by database
trigger. Database owners can still change database objects; production database
privileges and external audit retention require deployment configuration.

MFA, signing re-authentication, reverse-proxy rate limiting, audit browsing,
and the broader security-event response workflow remain future work. No
government-signing actions are exposed by this module.

## Files and schema

| Files | Purpose |
| --- | --- |
| `organization/department/`, `organization/position/` | Validated forms, view DTOs, guarded services/controllers and versioned entities |
| `security/`, `identity/entity/UserAccount.java`, `identity/repository/UserAccountRepository.java` | Database login, explicit roles, counters and account locking |
| `identity/bootstrap/`, `application-bootstrap-admin.yml` | Opt-in initial administrator command |
| `audit/AuditService.java` | Transactional, append-only event recording |
| `web/PageController.java`, `templates/`, `static/css/` | Login, home and maintenance screens |
| `static/vendor/bootstrap/` | Locally served Bootstrap 5.3.8 CSS and MIT license |
| `db/migration/V3__create_audit_log.sql` | Audit table, lookup indexes and mutation protection |
| `db/migration/V4__version_organization_master_data.sql` | Version columns for department/position optimistic locking |
| `src/test/java/gov/lgu/hrmis/` | Security, service, MVC and PostgreSQL workflow checks |

V1 and V2 migrations are unchanged. V3/V4 apply to existing foundation databases
through Flyway. No migration seeds people, passwords, or business records.
Bootstrap assets are served locally, with no runtime CDN dependency. The CSS
was verified against the SHA-384 digest published in the
[official Bootstrap download guide](https://getbootstrap.com/docs/5.3/getting-started/download/).
Session login follows [Spring Security's form login integration](https://docs.spring.io/spring-security/reference/6.5/servlet/authentication/passwords/form.html).

## Verification

Run `./mvnw.cmd verify` for unit/MVC checks and the executable JAR. Run
`./mvnw.cmd -Pintegration verify` for the full PostgreSQL checks. The latter
requires Docker or all three `TEST_DATABASE_URL`, `TEST_DATABASE_USERNAME`,
and `TEST_DATABASE_PASSWORD` variables described in the foundation document.
Tests use fictional data in isolated schemas, including actual password login,
role and CSRF boundaries, stale edit protection, duplicate codes, account
lockout, and atomic organization/audit writes.

On 2026-09-09, Maven `-Pintegration verify` passed with Java 21.0.12.1 and
PostgreSQL 17.11: 43 unit/MVC tests and 27 PostgreSQL integration tests, with
zero failures, errors, or skips. The executable JAR was built successfully.
The external test-database option was exercised; Docker startup was not.
Reports are in `target/surefire-reports` and `target/failsafe-reports`.

The packaged JAR also passed a separate smoke check using a temporary schema:
the nonweb administrator command created an account and exited, then the local
HTTP application served health/login and Bootstrap CSS, accepted an actual
CSRF-protected login, created and displayed a department and position, and
invalidated access after logout. The temporary application and test database
were stopped, and the smoke schema was removed. No operator account or
business data was created in an application database during verification.

The next module is employee master-data maintenance. Confirm HR's field
completeness, allowed employment-status values, and employee maintenance access
before exposing those records.
