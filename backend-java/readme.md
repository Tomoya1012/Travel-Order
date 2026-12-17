# LGU HRMO System

A web-based **Human Resource Management Office (HRMO) system for a
Philippine Local Government Unit (LGU)**, initially focused on
digitizing employee leave management and later expanding to QR-based
attendance.

The project replaces manual, paper-based HR processes with an auditable
and secure system while preserving the LGU's existing approval workflow.

## Project Status

The current verified baseline is V20 (853 tests), committed as `d7f0211` and
deployed to Daphne's existing LAN UAT installation. The subsequent
[leave option completeness pass](docs/LEAVE_OPTION_COMPLETENESS.md) documents
current selectable options and configuration gates. The earlier milestone
checkpoints below are historical, not the current feature-availability matrix.

LAN human UAT is the current phase. [Browser-only tester access](docs/UAT_ACCESS.md)
is active at **https://uat-hrmis.andapangasinan.com/** with verified public-trust
TLS; second-PC acceptance and human testing remain pending. Use the [single issue log](docs/UAT_ISSUES.md),
[release record](docs/UAT_RELEASE_LOG.md), and
[supervisor sign-off gate](docs/UAT_SUPERVISOR_SIGNOFF.md). Oracle is frozen until
the user explicitly confirms supervisor approval. No application features changed.

Local LGU UAT is installed at `C:\HRMIS` from checkpoint `be574a9`:
HTTPS fictional workflow, runtime database-role boundary, restart persistence and
installed backup/restore checks passed. All three automatic Windows services run
under restricted built-in accounts; the approved Public-profile HTTPS firewall
rule is verified. Second-PC LAN/certificate checks remain pending with the tester.
Deployment-only verification reran 24
production-configuration tests successfully; it did not rerun the 804-test milestone.
See [local deployment/status](docs/LOCAL_UAT_DEPLOYMENT.md),
[human UAT](docs/HUMAN_UAT.md), and [Oracle handoff](docs/ORACLE_CLOUD_DEPLOYMENT.md).
Human acceptance and production approval remain separate gates; no cloud deployment
or public DNS change has occurred.

Milestone 1 HR-completeness adds prospective Form 6 agency/officer snapshots,
both certification balances and private revision-bound supporting documents.
See [Form 6 design and verification](docs/FORM6_DOCUMENT.md) and
[supporting-document rules and limits](docs/SUPPORTING_DOCUMENTS.md).
Mandatory document categories remain unconfigured until HR approves them;
policy-dependent workflows were restricted at that historical checkpoint. **Milestone 1 verification is
complete:** 804 tests passed (267 unit/MVC + 537 PostgreSQL), including all previous
755 and 49 new cases, with zero failures, errors or skips. Fresh V19 and populated
V18-to-V19 migration, historical PDF preservation and executable JAR build passed.
Milestone 2 has not started; HR/legal/privacy decisions remain documented below.

Emergency recovery and launch-scope safeguards (F02/F03) are verified:
755 distinct tests passed with zero failures, errors or skips (713 existing + 42 new).
See the [verification and test accounting](docs/F02_F03_VERIFICATION.md),
[restricted recovery procedure](docs/F02_EMERGENCY_RECOVERY.md), and
[supported launch-scope matrix](docs/F03_SUPPORTED_LAUNCH_SCOPE.md).
Unsupported workflows remain blocked; the pending-issues report does not
reassign applications or rewrite historical evidence.

The administrative, leave-credit, work-time and read-only CSC calculation
foundations are implemented. See [the milestone handoff](docs/WORK_TIME_CSC_FOUNDATION.md)
for official sources, supported rules and cases requiring HR confirmation.

**Employee application checkpoint: 441 passing tests**, with zero failures, errors
or skips (237 unit/MVC and 204 PostgreSQL integration cases). The 392 earlier tests
are preserved; employee intake adds 49. Executable JAR: BUILD SUCCESS.
See [employee application handoff](docs/LEAVE_APPLICATION_FOUNDATION.md).

The Department Head stage now implements signed recommendations, return for
correction, preserved submission revisions and server-side executive routing.
See [Department Head workflow](docs/DEPARTMENT_HEAD_WORKFLOW.md) for verification,
official Form 6 semantics and outstanding HR policy questions.

**Committed checkpoint verification: 495 passing tests** (237 unit/MVC + 258 PostgreSQL),
zero failures/errors/skips. All 441 previous tests are preserved, with 54 new
Department Head cases. V1-V12 clean-schema verification and executable JAR:
**BUILD SUCCESS**.

The Mayor/Vice Mayor decision milestone is **completed at checkpoint `af4c2e7`**.
On September 15, 2026, all **559 tests passed** (237 unit/MVC + 322 PostgreSQL),
with zero failures, errors or skips. All 495 existing tests remain unchanged and
passing; 63 approving-authority workflow cases and one migration case are new.
Authorized V13 and clean V1–V13 migration passed; V1–V12 remain unchanged.
The executable Spring Boot JAR build and `git diff --check` passed. This stage
routes approved applications to pending HR certification.
See [approving-authority handoff](docs/APPROVING_AUTHORITY_WORKFLOW.md).

**HR Certification / Finalization: verified at checkpoint `ba64e4d`.**
On September 15, 2026, a clean full run passed **617 tests** (237 unit/MVC +
380 PostgreSQL), with zero failures, errors or skips. All 559 preceding cases
remain covered, plus 56 HR workflow cases and two migration cases. The
deterministic stale-balance test exposed a defect fixed by additive V15 posting
guards; V1–V14 and CSC calculations are unchanged from WIP commit `703adb6`.
Fresh V1–V15 migration, populated V14-to-V15 upgrade, executable Spring Boot JAR
and final diff checks passed. The workflow now ends at `FINALIZED` with one
certified deduction. See [HR certification handoff](docs/HR_CERTIFICATION_FINALIZATION.md).

**Finalized Form 6 PDF: verified, follow-up changes uncommitted.**
Resumed from WIP `9f58529`. On September 16, 2026, the clean full build passed
**645 tests** (237 unit/MVC + 408 PostgreSQL), with **0 failures/errors/skips**.
All 617 previous tests remain passing, plus 27 Form 6 document cases and one
fresh-schema migration case. V1–V16 migration, executable JAR build and
`git diff --check` passed. Finalized applications support one immutable historical
PDF, with owning-employee/routed-HR generation, viewing, printing and download.
Missing historical authority names/titles and the second leave-account balance
remain explicit. See [Form 6 document handoff](docs/FORM6_DOCUMENT.md) for limits
and verification details.

### Completed

-   Department management
-   Position management
-   Employee management
-   User authentication and login
-   Account creation
-   Password recovery
-   Role-based access control
-   Account enable/disable
-   Role assignment editing
-   Audit logging
-   Effective-dated signing authorities
-   Department-scoped authority resolution
-   Configurable leave types
-   Vacation Leave (VL) and Sick Leave (SL) configuration
-   Employee leave accounts
-   HR-verified opening balances
-   Immutable leave-credit transaction ledger
-   Leave-balance calculation from ledger transactions
-   Duplicate-reference/idempotency protection
-   Flyway database migrations
-   Integration and concurrency tests
-   Centralized Asia/Manila business clock with startup zone validation
-   Approved work schedules and effective-dated employee assignments
-   Historical schedule definition protection
-   Configurable holidays and non-working days
-   Per-date working-time calculation
-   CSC Tables I-IV and conditional compressed-workweek calculation
-   HR-only accrual and deduction/balance previews without ledger posting
-   Employee Form 6 drafts, previews, fresh electronic signature and submission
-   Department Head routed inbox, stored submission review and signed recommendation
-   Signed return for correction and employee resubmission with preserved history
-   Mayor/Vice Mayor signed approval/disapproval and routing to HR certification
-   Routed HR certification, fresh signature and transactional finalization
-   Exactly-once leave-credit deduction with immutable certification and history
-   Immutable finalized Form 6 PDF generation, viewing, printing and download

### In Development / Planned

-   Attachments
-   In-system notifications
-   Notifications and history polish
-   Production security hardening
-   Backup and restore procedures
-   HR User Acceptance Testing (UAT)
-   QR-based attendance module

## Current Leave Workflow

The system is being designed around the LGU's existing process:

``` text
Employee
   |
   v
Submit Leave Application
   |
   v
Department Head
Recommendation
   |
   v
Mayor / Vice Mayor
Decision
   |
   v
HR
Leave Credit Certification
   |
   v
Finalization
```

Leave credits are deducted only after the appropriate HR finalization
step. Rejections, returns for correction, and other workflow outcomes
will be recorded without destroying historical records.

## Leave Credit Design

The system uses an **auditable transaction ledger** rather than directly
editing an employee's current SL/VL balance.

Examples of ledger transactions include:

-   `OPENING_BALANCE`
-   `ACCRUAL`
-   `DEDUCTION`
-   `ADJUSTMENT_CREDIT`
-   `ADJUSTMENT_DEBIT`

Current balances are derived from ledger transactions.

Verified balances from existing HR records can be entered as opening
balances as of an approved cut-off date. Historical transactions before
that date do not need to be reconstructed when HR has certified the
opening balance.

All leave-credit values use decimal-safe arithmetic rather than
floating-point values.

## Signing Authorities

Signing authorities are effective-dated so changes in officials do not
alter historical records.

Supported authority types currently include:

-   Department Head
-   HR Certifier
-   Mayor
-   Vice Mayor

Department Heads are scoped to their respective departments. Authority
assignments retain their effective dates and historical records.

## Security and Auditability

The system is designed with government HR data and accountability
requirements in mind.

Current and planned controls include:

-   Spring Security
-   Role-based authorization
-   Server-side permission checks
-   Account disabling and session invalidation
-   Password confirmation for sensitive actions
-   Immutable audit records
-   Immutable leave-credit ledger entries
-   Database constraints and referential integrity
-   Duplicate-operation protection
-   Effective-dated administrative records
-   Transactional operations
-   Upload validation and protection
-   HTTPS for production
-   Backup and restore verification

Corrections to leave-credit records are made through new compensating
transactions rather than modifying historical ledger entries.

## Technology Stack

### Backend

-   Java
-   Spring Boot
-   Spring Security
-   Spring Data JPA / Hibernate
-   Maven

### Database

-   PostgreSQL
-   Flyway database migrations

### Web Application

The HR, administrator, approving-authority, and employee interfaces are
served as a web application and are intended to be accessible through
modern desktop and mobile browsers.

### Future Attendance Terminal

The planned attendance module will use a dedicated QR scanner at the LGU
gate. Employee IDs will contain QR identifiers that are scanned by a
controlled attendance terminal.

The planned architecture is:

``` text
Employee ID QR
      |
      v
Dedicated QR Scanner
      |
      v
Gate Attendance Terminal
      |
      | HTTPS / Offline Queue + Sync
      v
Spring Boot Server
      |
      v
PostgreSQL
```

Attendance is intentionally separated from the initial leave-management
priority.

## High-Level Architecture

``` text
                         Internet
                            |
                            v
                    +----------------+
                    |  Spring Boot   |
                    |  Web / API     |
                    +-------+--------+
                            |
                    +-------v--------+
                    |  PostgreSQL    |
                    +----------------+
                       ^          ^
                       |          |
              +--------+          +---------+
              |                             |
      Employee / HR /              Future QR
      Approver Browser          Attendance Terminal
```

## Roles

The system uses role-based access control. Responsibilities include:

**Employee** - Access own HR information - View leave balances and
history - Submit and track leave applications

**Department Head** - Access applications explicitly routed to the account -
Recommend approval/disapproval, or return for correction with a fresh signature

**Mayor / Vice Mayor** - Review requests routed to the appropriate
approving authority - Record approval decisions

**HR** - Maintain leave configuration - Verify opening balances -
Maintain auditable credit adjustments - Certify/finalize leave according
to approved workflow - Generate authorized reports and documents

**System Administrator** - Manage system configuration, accounts, roles,
and authorized administrative functions

Exact permissions are enforced server-side and may be further refined as
requirements are finalized.

## Development Roadmap

### Phase 1 --- Leave Management

1.  Administrative foundation --- **Completed**
2.  Signing authorities --- **Completed**
3.  Leave types, accounts, opening balances, and ledger ---
    **Completed**
4.  Work schedules and holidays --- **Completed**
5.  Working-day and read-only CSC calculation foundation --- **Completed**
6.  Employee Leave Application --- **Completed**: CSC Form No. 6 data capture,
    drafts, fresh applicant electronic signature and submission/status tracking
    through `PENDING_DEPARTMENT_HEAD`
7.  Department Head recommendation, signed return and executive routing --- **Completed**
8.  Mayor/Vice Mayor signed decision and routing to HR certification --- **Completed**
9.  HR certification and transactional finalization --- **Completed**
10. Finalized CSC Form No. 6 PDF generation --- **Verified**, with documented historical-data limits
11. Prospective Form 6 completeness and narrow supporting-document intake --- **Implementation complete; verification in progress**
    Notifications and other leave-history polish remain separate work.
12. Security hardening, deployment, backup/restore, and UAT

### Phase 2 --- Attendance

-   QR employee identification
-   Dedicated gate scanner
-   Time-in/time-out
-   Offline attendance queue
-   Automatic synchronization
-   Attendance corrections with audit trail
-   Work-schedule integration
-   DTR and attendance reports

### Future Enhancements

Potential later modules may include payroll integration, expanded
employee self-service, additional HR records, and other approved LGU HR
functions.

## Testing

The project currently has:

``` text
645 tests passing (including finalized Form 6 documents)
0 failures
0 errors
0 skipped
```

Testing includes existing administrative functionality as well as
leave-foundation cases such as:

-   Authorization
-   Signing-authority date resolution
-   Department scope
-   Overlapping authority assignments
-   Leave-account uniqueness
-   Verified opening balances
-   Ledger calculations
-   Adjustments
-   Ledger immutability
-   Duplicate/idempotent operations
-   Concurrency
-   Audit behavior
-   Database safeguards

The latest verification includes all printed CSC table entries, business-time
boundaries, schedule history, calendar conflicts/audit rollback, exactly-once
finalization and immutable Form 6 documents with historical data and access controls.
All 617 earlier cases remain passing. Run `./mvnw.cmd -Pintegration verify`
with Docker or the documented isolated PostgreSQL test database configuration.
Running only `test` or `package` does not execute PostgreSQL integration tests.

## Data Privacy

This repository must **not contain real employee personal information,
leave balances, passwords, signatures, medical documents, or production
credentials**.

Development and automated testing should use fictional or sanitized
data.

Environment-specific secrets must be supplied through appropriate
configuration mechanisms and must not be committed to source control.

## Government / CSC Requirements

The project is intended for Philippine LGU use. Leave rules and
calculations are to be implemented based on applicable **Civil Service
Commission (CSC)** rules and HR-confirmed LGU procedures.

Business rules that have not been formally confirmed must not be guessed
or permanently hard-coded.

The system is also intended to be reviewed against applicable government
ICT, cybersecurity, privacy, records-management, and deployment
requirements before production use.

> **Important:** This project should not be described as CSC-, DICT-,
> privacy-, or legally compliant solely because of its technology stack.
> Production compliance requires review and approval by the appropriate
> LGU and government authorities.

## Documentation

Project-specific implementation and handoff documentation is maintained
under the `docs/` directory.

Current foundation documentation:

``` text
docs/LEAVE_FOUNDATION.md
docs/WORK_TIME_CSC_FOUNDATION.md
docs/LEAVE_APPLICATION_FOUNDATION.md
docs/DEPARTMENT_HEAD_WORKFLOW.md
```

## Build

This is a Maven-based Spring Boot project.

Typical development commands:

``` bash
./mvnw test
./mvnw clean package
```

On Windows:

``` powershell
.\mvnw.cmd test
.\mvnw.cmd clean package
```

Database configuration and other environment-specific settings should
follow the project's existing configuration and documentation.

## Repository Notice

This project is under active development for an LGU HRMO workflow.
Features, database structures, and business rules may change as
requirements are validated with HR and other authorized stakeholders.

Do not use development builds or sample calculations as official
employee records until the system has completed validation, security
review, migration verification, and User Acceptance Testing.
