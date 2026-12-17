# First module: project and identity foundation

This document records the first module. Development has continued with
[organization maintenance and authentication](ORGANIZATION.md); that document
describes the current HTTP access policy, screens, administrator setup, and tests.
The closed HTTP policy and lack of login described below are historical.

The first task in [readme.md](../readme.md) creates the application skeleton,
organization and identity persistence, safe role seeds, and basic tests. This
module provides those building blocks. It does not yet provide login, master-data
screens, leave applications, approval, credit posting, or document generation.

## Implementation plan and current scope

1. Bootstrap a Java 21 / Spring Boot 3.5 Maven project with PostgreSQL, Flyway,
   JPA, validation, security, Thymeleaf, and a health endpoint.
2. Create the seven identity and organization tables and seed the six system
   roles without creating accounts or people.
3. Map the tables to JPA entities and repositories, keeping role assignment
   separate from signing authority.
4. Verify the closed HTTP boundary and persistence against PostgreSQL.
5. Review this foundation before starting the next module described below.

The security configuration permits only `GET /actuator/health`. Other requests
are denied, including requests carrying a `SYSTEM_ADMIN` role. There is no
generated default user, form login, or HTTP Basic authentication. Health output
does not expose component details. This is a foundation, not a completed
authentication or authorization implementation.

## Files

| Files or directory | Purpose |
| --- | --- |
| `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/wrapper/` | Dependencies, Maven Wrapper, and optional integration-test profile |
| `.gitignore`, `.gitattributes`, `.editorconfig` | Local artifact exclusions and text conventions |
| `src/main/java/gov/lgu/hrmis/HrmisApplication.java` | Application entry point |
| `src/main/java/gov/lgu/hrmis/common/persistence/` | Generated UUIDs and entity timestamp callbacks |
| `src/main/java/gov/lgu/hrmis/organization/` | Department and position entities/repositories |
| `src/main/java/gov/lgu/hrmis/employee/` | Employee entity/repository |
| `src/main/java/gov/lgu/hrmis/identity/` | Accounts, roles, assignments, signing authorities, and repositories |
| `src/main/java/gov/lgu/hrmis/security/` | Closed request policy and password encoder configuration |
| `src/main/resources/application.yml`, `application-local.yml` | Environment-based database configuration and local HTTP profile |
| `src/main/resources/db/migration/V1__create_identity_and_organization_tables.sql` | Initial schema |
| `src/main/resources/db/migration/V2__seed_system_roles.sql` | Six system role definitions |
| `src/test/java/gov/lgu/hrmis/`, `src/test/resources/` | Security checks and PostgreSQL persistence integration tests |
| `docs/FOUNDATION.md` | Setup, schema decisions, and next steps |

The original `readme.md` remains the requirements document and is unchanged.

## Build and run on Windows

Prerequisites are Java 21 and access to Maven Central for the first build.
The wrapper uses Maven Wrapper 3.3.4 and pins Maven 3.9.16; a separate Maven
installation is unnecessary. The application uses Spring Boot 3.5.16.
PostgreSQL 17 is required for running the application or the persistence tests.

From the repository root in PowerShell:

```powershell
.\mvnw.cmd verify
```

This compiles all test sources, runs the security tests, and builds the
application. It does not run the PostgreSQL integration tests. Run the full
foundation checks with:

```powershell
.\mvnw.cmd -Pintegration verify
```

The integration profile runs the `*IT` tests through Maven Failsafe. By default,
it requires a running Docker-compatible engine and starts a disposable
`postgres:17.11-alpine` container. Selecting the profile fails if the database
cannot start; it does not silently skip persistence tests.

Alternatively, point the integration tests at a dedicated PostgreSQL test
database using all three variables:

```powershell
$env:TEST_DATABASE_URL = 'jdbc:postgresql://localhost:5432/hrmis_test'
$env:TEST_DATABASE_USERNAME = Read-Host 'Test database username'
$env:TEST_DATABASE_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Test database password' -AsSecureString)).Password
.\mvnw.cmd -Pintegration verify
```

The test account needs permission to create a schema. Each run creates a unique
`hrmis_it_<UUID>` schema and removes that schema during normal test teardown.
An interrupted process may leave its test schema behind. Test configuration
does not fall back to the application's `DB_*` variables.

Create an empty local application database and provision its database account
separately. The account must be able to apply the initial migrations. Supply
credentials through the environment; no accounts or credentials are seeded.

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/hrmis'
$env:DB_USERNAME = Read-Host 'Application database username'
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Application database password' -AsSecureString)).Password
$env:SPRING_PROFILES_ACTIVE = 'local'
.\mvnw.cmd spring-boot:run
```

Use `local` only for local HTTP development. It binds to `127.0.0.1` and permits
session cookies over HTTP. The default configuration uses secure cookies and
also defaults to loopback binding. `SERVER_ADDRESS` and `SERVER_PORT` configure
the default binding. Once the database connection and startup succeed, check
`http://127.0.0.1:8080/actuator/health`. A browser login page is not implemented.

Flyway applies migrations on startup. Hibernate validates the resulting schema
and does not create or update it. Flyway clean is disabled.

If using the portable JDK downloaded into this workspace during setup, these
optional settings keep the tool installation and wrapper cache local:

```powershell
$env:JAVA_HOME = (Resolve-Path '.tools/jdk-21.0.12.1+1').Path
$env:MAVEN_USER_HOME = Join-Path (Get-Location) '.tools/maven-home'
.\mvnw.cmd --version
```

The `.tools` directory is ignored and is not part of the project's distributable
source. On another checkout, install Java 21 and set `JAVA_HOME` to that JDK.

## Schema and assumptions

All principal table IDs are UUIDs. JPA generates IDs; PostgreSQL also provides
`gen_random_uuid()` defaults for controlled SQL inserts. Auditable timestamps
use `TIMESTAMPTZ`, with application callbacks maintaining `updated_at` and
database defaults supplying initial timestamps. Direct SQL updates must maintain
their own `updated_at` value.

| Table | Enforced relationships and constraints |
| --- | --- |
| `departments` | Unique, nonblank code; required nonblank name |
| `positions` | Required nonblank title; titles are not assumed unique |
| `employees` | Unique nonblank employee number; required department, position, first name, and last name; optional nonnegative `NUMERIC(14,2)` salary |
| `user_accounts` | Unique nonblank username; unique nullable email and employee link; required password hash; nonnegative failed-login count; accounts start disabled |
| `roles` | Unique nonblank code and required nonblank name |
| `user_roles` | Composite primary key `(user_id, role_id)`; required assignment timestamp; assigning user is nullable for bootstrap/system assignments |
| `signing_authorities` | Required user and start date; optional end date must be on or after the start date; department heads require a department |

Foreign keys preserve referenced records by rejecting conflicting deletes.
Indexes support foreign-key lookups and active signing-authority searches.
Authority types are `DEPARTMENT_HEAD`, `HR_CERTIFIER`, `MAYOR`, and `VICE_MAYOR`.
Seeded roles are `EMPLOYEE`, `DEPARTMENT_HEAD`, `HR`, `MAYOR`, `VICE_MAYOR`, and
`SYSTEM_ADMIN`. A role row or role assignment does not grant signing authority
by itself; `SYSTEM_ADMIN` is not an approving authority.

The following decisions remain for the corresponding application modules:

- Usernames and email addresses are stored without case normalization. Current
  uniqueness uses database string comparison; login normalization policy must
  be settled before implementing account lookup and provisioning.
- Employee salary, employment status, and date hired are nullable for initial
  master-data setup. Department and position are required. Confirm field
  completeness and accepted employment-status values with HR before data entry.
- Authority date ranges allow an inclusive end date. Overlapping assignments
  are not prohibited by this schema. OIC/delegation, conflict resolution, and
  authorization scope require policy and service-layer implementation.
- Timestamp callbacks provide creation/update metadata, not the complete
  audit/security-event history required by the final application.

## Verification and next module

Security tests cover public health access, security headers, denied private
routes, denied administrator access to unimplemented routes, and absence of a
default account. PostgreSQL integration tests cover migration validation, safe
role seeds, entity/relationship persistence, duplicate identities and role
assignments, department requirements, and signing-authority scope/date behavior.
Test data is fictional. On 2026-09-08, Maven `-Pintegration verify` passed with
Java 21.0.12.1 and a temporary PostgreSQL 17.11 instance: 3 security tests and
8 persistence tests, with zero failures, errors, or skips. The executable JAR
was built successfully. This run used the external test-database option;
the Docker/Testcontainers startup path was not exercised on this machine.
Execution reports are in `target/surefire-reports` and `target/failsafe-reports`.
The packaged application was also started against the temporary database:
both migrations applied, `GET /actuator/health` returned `200` with
`{"status":"UP"}`, and `/employees` returned `403`. The temporary application
and PostgreSQL processes were stopped after verification.

Following the README's order, the next module should expose department and
position master-data maintenance, then employee maintenance, with authentication
and explicit role/scope checks established before enabling those HTTP routes.
Account provisioning and signing-authority management follow. Leave types,
accounts, the opening-balance ledger, and the leave workflow remain later work.
Bootstrap 5 assets and application screens have not been added. Attendance
remains Phase 2.

Official references: [Spring Boot 3.5 documentation](https://docs.spring.io/spring-boot/3.5/),
[Maven Wrapper](https://maven.apache.org/wrapper/), and
[PostgreSQL for Windows](https://www.postgresql.org/download/windows/).
