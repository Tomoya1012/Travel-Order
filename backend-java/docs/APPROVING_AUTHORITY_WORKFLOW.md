# Mayor / Vice Mayor decision milestone — verified working tree

Starting checkpoint: `43f723b`, Department Head workflow, 495 passing tests
(237 unit/MVC + 258 PostgreSQL), V1–V12 and executable JAR verified.
The original tests and V1–V12 are unchanged.

## Verification — September 15, 2026

**559 tests pass: 237 unit/MVC + 322 PostgreSQL integration cases, with zero
failures, errors or skips.** All 495 existing tests remain unchanged and passing.
The 64 new cases comprise 63 approving-authority workflow cases and one dedicated
fresh-schema migration case. No implementation fixes were needed during verification.

The existing repository-local PostgreSQL 17.11 instance was restarted on loopback.
The existing test configuration creates and removes a random isolated schema per
integration class. Flyway applied V1–V13 successfully from an empty schema;
validation and the dedicated integrity-guard assertions passed. V13 was added with
explicit user authorization. V1–V12 remain unchanged.

Verification used the repository-local Maven 3.9.16 installation directly, offline,
with `-Dmaven.repo.local=C:/hrmosystem/.tools/m2` and the existing `TEST_DATABASE_*`
environment configuration. No verification script or ExecutionPolicy Bypass was used.

1. `mvn -o -Pintegration -Dtest=SignatureImageTest -Dit.test=ApprovingAuthorityMigrationIT verify`: passed.
2. `mvn -o -Pintegration -Dtest=SignatureImageTest -Dit.test=ApprovingAuthorityWorkflowIT verify`: 63 focused cases passed.
3. `mvn -o -Pintegration verify`: all 559 tests passed.
4. `mvn -o -DskipTests package`: executable Spring Boot JAR **BUILD SUCCESS**;
   tests were intentionally not repeated after the successful full suite.
5. `git diff --check`: passed.

The JAR manifest identifies `JarLauncher` and `gov.lgu.hrmis.HrmisApplication`;
the archive includes V13, approving-authority services and screens. Intended files
contain no secrets or private employee data. Tools, local credentials, logs,
build output and downloaded CSC artifacts remain ignored. Work is uncommitted.
No deployment or standalone packaged-JAR browser smoke test is claimed.

## Implemented and verified

- `ApprovingAuthorityService`: pending inbox, current route authorization,
  immutable submission/calculation review, applicant and Department Head signatures.
- `ApprovingAuthorityController`: review, validated decision form, signing screen,
  multipart commit and authorized signature reads.
- `ApprovingAuthoritySigningService`: existing `SignatureImage` validation and
  password confirmation, followed by the transactional writer.
- `ApprovingAuthorityWriter`: fixed ten-minute signing intent, decision evidence,
  workflow events, atomic HR routing and success audits.
- Employee detail/history and shared decision summary show the final decision,
  date, reason and approval particulars.

The approval event is `APPROVING_AUTHORITY_APPROVED`; it represents the conceptual
“approved by approving authority” step. There is no separately committed
`APPROVED_BY_APPROVING_AUTHORITY` application state.

```text
PENDING_APPROVING_AUTHORITY
  approve + evidence + APPROVING_AUTHORITY_APPROVED
  + HR route snapshot + ROUTED_TO_HR_CERTIFIER (one transaction)
    -> PENDING_HR_CERTIFICATION

PENDING_APPROVING_AUTHORITY
  disapprove + reason + evidence + APPROVING_AUTHORITY_DISAPPROVED
    -> DISAPPROVED (terminal; no HR route)
```

Any approval/routing/evidence/event/audit failure must leave the application
pending and produce no committed final decision or HR route.

## Official Form 6 semantics

Source: [CSC Form No. 6, Revised 2020, official CSC download](https://www.csc.gov.ph/downloads/category/298-mc-no-05-s-2021-amendment-to-omnibus-rules-on-leave-csc-mc-no-41-s-1998-as-amended?download=2331:cs-form-no-6-revised-2020-application-for-leave-secured).

Section 7.C is “APPROVED FOR”: days with pay, days without pay, and others
(specify). Section 7.D is “DISAPPROVED DUE TO”. The decision form preserves
separate decimal paid/unpaid quantities, other particulars, optional approval
remarks and a required disapproval reason. Decision fields are fixed before signing.

Current local implementation choice: approval covers all submitted working days;
the officer must allocate all those days with pay and zero without pay for launch.
Nonblank other particulars are blocked before approval; historical fields remain
preserved. Disapproval requires blank approval fields. See the current
[launch-scope matrix](F03_SUPPORTED_LAUNCH_SCOPE.md).
Partial approvals and other numerical categories need HR policy confirmation.
This choice is not asserted to be a CSC requirement. HR final validation and
credit sufficiency are enforced by the implemented HR certification stage.

## Authorization, signatures and routing

Generic Mayor/Vice Mayor roles are insufficient. Both read and action paths
resolve the current revision's persisted APPROVING_AUTHORITY route and exact
account/type. Pending work requires the original assignment ID, account, type
and version to remain active and effective on the Asia/Manila business date.
Current account eligibility, credentials version and role are rechecked.
Retired, replaced, expired and future assignments cannot act; another authority
is never silently substituted. Historical detail remains readable by the routed,
eligible account with the matching role after its completed decision.

An electronic signature uses the existing 600×200 PNG validator, size/drawing
checks, SHA-256 metadata and signature canvas. Every action requires a fresh
capture and current-password confirmation. No password is stored in decision
evidence or success audits. This is not PKI digital signing.

HR_CERTIFIER resolution uses the frozen application department and routing date.
An effective scoped assignment takes precedence; only an empty effective scoped
result permits the existing global fallback. An ineligible scoped assignee does
not fall back. Exactly one eligible HR account is required. No browser-selected
HR account or assignment is accepted. Self-routing to the applicant or the
approving actor is rejected pending an alternate-authority policy.

The HR snapshot preserves assignment ID/version, account/name, authority type,
department, revision and routing timestamp. Later configuration changes do not
reroute approved work. No HR inbox or certification action is added.

## Evidence, audit and concurrency design

The decision row references its signing challenge, application revision,
executive route and Department Head recommendation. It preserves actor/type,
decision, remarks, Form 6 particulars, signing time, image and SHA-256.
Workflow events reference the decision and relevant route.

The writer uses SERIALIZABLE transactions, ordered account locks, application
lock/version checks, ordered assignment locks and the existing shared authority
change guard. It revalidates authority resolution and challenge expiry after
locks. Duplicate/replayed or competing submissions must produce one decision.
Conflicting attempts fail and require review; they are not silently retried.

Success audits use the existing immutable audit service for approval/disapproval,
HR routing and signing. Generic audit details contain references, revision,
route/evidence identifiers and hash, not medical details or decision remarks.
Password failures retain existing authentication auditing/lockout behavior.

The new writer has no leave-credit service or ledger repository dependency.
Tests compare full ordered ledger contents around decisions, routing failures,
retries and races. Those checks passed against PostgreSQL.

## V13 schema changes — verified

V13 extends five named status/action/stage/authority CHECK constraints. It adds
`leave_authority_challenges`, `leave_authority_decisions`, event
`authority_decision_id` and targeted indexes. All earlier migrations are preserved.

It extends the existing `guard_leave_application`, `require_submitted_leave_child`
and `verify_leave_submission` functions while retaining their earlier guards.
It adds immutable decision/challenge protections and deferred completion checks
covering challenge, actor, revision, recommendation, route, signature/event,
pay allocation and final state. Approval must require its HR route; disapproval
must forbid one. Unique constraints prevent duplicate decision/challenge use.

Clean V1–V13 migration, focused PostgreSQL cases, all existing tests and the
executable JAR build passed using the existing Maven integration profile.

## Routes and screens

| Route | Purpose |
| --- | --- |
| GET /approving-authority/leave | Routed pending inbox |
| GET /approving-authority/leave/{id} | Stored review and decision form |
| POST /approving-authority/leave/{id}/sign | Validate and fix signing intent |
| POST /approving-authority/leave/{id}/commit | Signed final decision |
| GET /approving-authority/leave/{id}/signature | Applicant PNG, authorized/no-store |
| GET /approving-authority/leave/{id}/head-signature | Head PNG, authorized/no-store |
| GET /my/leave/{id} | Existing employee detail, extended decision/history |

Mutation routes retain CSRF. Forms bind only version, decision and particulars.
Server-owned actor, status, timestamps, evidence ownership and HR route are not
bindable. Remarks use escaped Thymeleaf output.

## Tests added and passing

`ApprovingAuthorityWorkflowIT` adds 63 passing parameter-expanded cases covering routed Mayor/Vice Mayor decisions,
unrelated roles/accounts, stale account/assignment eligibility, password and
signature validation, fields/reasons, HR failures and scoped/global resolution,
ambiguous resolver results, self-routing, rollback injection, competing
decisions/authority retirement, retries, CSRF/mass assignment, historical
snapshots, immutable/unique evidence and unsigned/orphan database transitions.
`ApprovingAuthorityMigrationIT` adds one passing clean-schema migration and
integrity-guard case. Fixtures are explicitly fictional. Existing test sources remain unchanged.

## Not yet implemented

HR certification, final CSC validation, final credit sufficiency checks,
deduction/finalization, official Form 6 PDF, production notifications, deployment
and UAT. No attendance or payroll work belongs to this milestone.

## Requires HR / legal / policy confirmation

- Mayor versus Vice Mayor jurisdiction and alternate/replacement authority recovery.
- Electronic-signature acceptance, retention and accessibility.
- Full-day approval allocation, partial approvals, other categories and pay wording.
- Local disapproval wording, mandatory remarks and any appeal/reapplication policy.
- Scoped/global HR certifier selection, multiple certifiers and segregation of duties.
- The LGU's local order of decision, certification and finalization.

Known UI limits: unpaginated pending inbox, no separate processed list, historical
review by detail URL, JavaScript/pointing-device signature capture. No deployment
or production-readiness claim follows from this verification.

The next milestone is routed HR Certification
with final CSC/credit validation and transactional, idempotent finalization.
