# Workflow events, serialization guards, and business dates

Starting checkpoint: `12401aa` (671 passing cases; Flyway V1–V17).
V18 is additive. Earlier migration files and historical evidence are unchanged.

## F05 action/evidence matrix

Every new event requires a route and exactly one of the four evidence references.
The event, route, and evidence must identify the same application and current
submission revision. `actor_id` must equal the evidence signer; `occurred_at`
must equal its `signed_at`. An action event uses the evidence's own route and
remarks. A routing event uses its destination route, has null remarks, and its
timestamp must also equal the destination route's `routed_at`.

| Event action | Required evidence and action | Actor | Event route/stage | State at insertion → required state at commit |
|---|---|---|---|---|
| `SUBMITTED` | Applicant signature, revision 0 | Applicant/creator | Department Head | Pending Head → Pending Head |
| `EMPLOYEE_RESUBMITTED` | Applicant signature, revision > 0 | Applicant/creator | Department Head | Pending Head → Pending Head |
| `ROUTED_TO_DEPARTMENT_HEAD` | Same applicant signature | Applicant/creator | Department Head | Pending Head → Pending Head |
| `DEPARTMENT_HEAD_RECOMMENDED` | Head action `FOR_APPROVAL` | Routed Head | Department Head | Pending Head → Pending Authority |
| `DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL` | Head action `FOR_DISAPPROVAL` | Routed Head | Department Head | Pending Head → Pending Authority |
| `DEPARTMENT_HEAD_RETURNED` | Head action `RETURN_FOR_CORRECTION` | Routed Head | Department Head | Pending Head → Returned |
| `ROUTED_TO_APPROVING_AUTHORITY` | Head action `FOR_APPROVAL` or `FOR_DISAPPROVAL` | Routed Head | Approving Authority | Pending Head → Pending Authority |
| `APPROVING_AUTHORITY_APPROVED` | Authority decision `APPROVE` | Routed authority | Approving Authority | Pending Authority → Pending HR |
| `APPROVING_AUTHORITY_DISAPPROVED` | Authority decision `DISAPPROVE` | Routed authority | Approving Authority | Pending Authority → Disapproved |
| `ROUTED_TO_HR_CERTIFIER` | Authority decision `APPROVE` | Routed authority | HR Certification | Pending Authority → Pending HR |
| `HR_CERTIFIED_FINALIZED` | HR certification linked to deduction | Routed HR certifier | HR Certification | Pending HR → Finalized |

Applicant timestamps also match the application's `submitted_at` and initial
route's `routed_at`; applicant remarks are null. HR event remarks are null.
Existing evidence validators continue checking signed challenges, signature
hashes, assignments, revision capture, calculations, and the exact deduction.

The V13 checks validated some references only when non-null, and parent lifecycle
checks were not necessarily invoked by a child-only append. V18 adds a before-insert
validator plus a deferred completion constraint. A per-application row lock
serializes appends with transitions. New events cannot be appended to drafts,
returned, disapproved, finalized, or superseded revisions. The application must
finish the corresponding transition before commit. A returned application can
still be edited and resubmitted: its new events belong to the new revision after
the submission transition. Prior events remain immutable and are not revalidated
against the application's later state.

The tests inject malformed SQL event values before production database validation,
using otherwise valid evidence to avoid false positives from duplicate keys.
They also attempt unsupported direct inserts, verify valid return/resubmit and
terminal histories, and compare event/evidence/ledger/audit rows after rollback.

## F06 serialization guards

V7 and V8 incremented singleton guard revisions without checking the affected row
count. V18 preserves the existing locking scope and overlap rules, but raises
SQLSTATE `23514` if either singleton is missing. Delete and truncate triggers
protect `signing_authority_guard`, `employee_schedule_guard`, and the V15
`leave_account_posting_guards`. V15 already rejects missing posting guards;
V17's employee absence guards already reject missing rows and deletion/truncation.
V10's inactive-schedule check locks the schedule itself and has no singleton.
Java workflow guard reads use `queryForObject`, which fails when no row exists.

V18 inserts missing singleton/posting guards without resetting existing revisions.
It creates no new global application lock. Tests simulate missing guards only in
transactions that roll back both the row removal and test-only trigger disabling.
The upgrade tests exercise both preserved guards and missing guard backfilling,
with finalized workflow history and ledger rows checked for unchanged contents.

## F04 business time

`hrmis.business-zone` / `HRMIS_BUSINESS_ZONE` must be exactly `Asia/Manila`.
Startup rejects other zone identifiers, including another zone currently sharing
the same offset. This aligns Java business dates with V14's established invariant
without editing V14. The default remains Manila. The JVM/OS timezone may differ.
Technical timestamps remain `Instant`-based and PostgreSQL `TIMESTAMPTZ`.
An injected primary test clock remains supported.

Tests cover startup acceptance/rejection and real finalization at
`2026-08-31T15:59:59Z` and `2026-08-31T16:00:00Z`, expecting posting dates
August 31 and September 1 respectively, while preserving the signed/event instants.

## Verification result — September 16, 2026

| Suite | Passing cases |
|---|---:|
| Unit/MVC | 241 |
| Full PostgreSQL integration | 472 |
| Total | 713 |

Zero failures, errors, or skips. The 671 baseline cases are retained; the former
UTC-acceptance assertion now tests the required rejection contract. New cases:
20 F05, 14 F06, 6 F04 (4 unit and 2 integration), and 2 populated upgrades = 42.
Focused F04 coverage totals 9 cases including the 3 existing time tests.

Fresh Flyway migration/validation through V18 and both populated V17→V18 modes
passed. Existing finalized applications, submission snapshots, signatures,
recommendations, decisions, certifications, events, and ledger rows were unchanged
by the upgrade. New complete workflows also succeeded after upgrading.

Maven `test`/`verify` checks completed with `BUILD SUCCESS`; the packaged executable
JAR contains Spring Boot's `JarLauncher` and `gov.lgu.hrmis.HrmisApplication` as its
start class. V1–V17 are unchanged. No F01/F08 production or test files were changed.
`git diff --check` passed. Logs, local database files, tools, and build artifacts
remain ignored and outside the intended change set. No automatic commit was made.
