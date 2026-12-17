# HR certification and finalization

Starting checkpoint: `af4c2e7`, approving-authority workflow, 559 passing tests.
Verification resumed from WIP commit `703adb6`.
This milestone ends at `FINALIZED`. Official Form 6 PDF, expanded attachments,
notifications, deployment, attendance, QR and payroll are outside this change.

## Authorization and screens

`/hr-certification/leave` lists pending applications for the exact snapshotted
HR_CERTIFIER account. An HR role alone is insufficient. Detail, preparation,
finalization and signature reads require the persisted HR role and routed user.
Account enablement, lockout, password-change requirement and credentials version
are rechecked. Pending actions require the original assignment ID, user, type,
version and effective dates. No replacement certifier is silently substituted.
Retired assignment recovery requires an explicit future policy/workflow.

| Method and route | Purpose |
| --- | --- |
| GET `/hr-certification/leave` | Pending routed inbox |
| GET `/hr-certification/leave/{id}` | Submitted estimate, current final review or preserved certification |
| POST `/hr-certification/leave/{id}/sign` | Freeze reviewed calculation and current balance in a ten-minute signing challenge |
| POST `/hr-certification/leave/{id}/finalize` | Confirm password/signature and atomically finalize |
| GET `/hr-certification/leave/{id}/signature` | Routed HR's historical signature, `Cache-Control: no-store` |

All mutation routes retain CSRF. Only version, challenge, password and image are
accepted as action inputs. Actor, route, balance, charge, ledger reference, dates,
status and signature owner are server-owned. Historical detail remains available
to the eligible routed HR user after finalization; further actions are rejected.

## Final CSC validation and policy boundary

The HR writer calls the existing `LeaveCalculationService` deduction path. It
uses the shared working-time engine behind `WorkingTimeCalculator`, existing CSC
policy registry/tables, schedules, official calendar and compressed-week rules.
This introduces no new CSC rates or balance conversion rules. All amounts use
`BigDecimal` and the existing three-decimal credit precision.

The supported path is ordinary active credit-based VL/SL with fully paid approval,
current HR intake readiness and a complete positive calculated charge. Existing
half/full-day inputs are reused; arbitrary minute inputs are not added to intake.
Changed schedule/calendar calculation facts now block finalization, including a
changed charge with the same working-day count. See the
[launch-scope and continuity contract](F03_SUPPORTED_LAUNCH_SCOPE.md).
The submitted estimate is never replaced. A separate immutable certification
preserves the final per-date calculation, policy references, schedule versions,
readiness ID, balance before/after, charge and posting date.

Block finalization for missing accounts/schedules/readiness, unsupported policy
facts, nonpositive charge, insufficient balance, changed approved working-day
allocation, unpaid allocation, other approval particulars, commutation or abroad
travel requiring supporting-document review. Calendar changes require renewed
readiness verification. No negative balance clamping, automatic LWOP conversion,
leave-type switching or partial approval is performed.

HR must confirm policies for unpaid/other allocations, revised approvals after
calendar changes, commutation, overseas supporting documents, alternative leave
regimes, authority replacement and any exception permitting insufficient credits.
The existing calculation policy's unresolved cases remain blockers.

## Signing and atomic transaction

Preparation saves an immutable challenge containing the application version,
revision, actor, credentials version and reviewed final calculation/balance.
HR draws a fresh 600×200 PNG and confirms the current password, using the existing
signature validator and authentication service. The challenge expires after ten
minutes. The commit recalculates and compares the result with the signed intent;
changed calculation, readiness or balance requires another review and signature.

The workflow transaction uses SERIALIZABLE isolation and performs:

1. Lock/revalidate the HR account and application; require `PENDING_HR_CERTIFICATION`.
2. Lock the exact authority assignment and shared authority guard; recheck eligibility.
3. Lock the leave-account row and posting guard, recalculate and re-read the ledger.
4. Verify reviewed intent, complete policy facts and sufficient current balance.
5. Call `LeaveCreditService.finalizeDeduction`, preserving existing ledger invariants.
6. Insert immutable certification and signature evidence, linked to the deduction.
7. Insert the workflow event, set `FINALIZED`, record success audits and commit.

The account lock uses a scalar database row-lock query because Hibernate cannot
upgrade the lock of an already-loaded immutable account entity. V15 adds a separate
posting guard whose revision advances atomically with every ledger insertion.
Finalization locks that guard alongside the account: PostgreSQL rejects a
SERIALIZABLE transaction if a posting changed the guard after its snapshot.
The deterministic adjustment-before-account-lock test exposed why locking the
immutable account alone was insufficient with READ COMMITTED adjustments.
Manual adjustments retain their existing isolation, idempotency and audit behavior.
Posting uses the Asia/Manila finalization date and its current ledger balance;
historical balances are not rewritten. Future-dated credits do not fund today's
finalization.

Workflow failures roll back deduction, evidence, event, application transition and
success audits together. Existing password confirmation runs separately: security
audit and lockout counters intentionally persist even if certification fails.
This preserves the established security behavior; it does not create leave writes.

## Exactly-once deduction and database integrity

V14 implements the milestone; additive V15 fixes the stale-balance defect found
during checkpoint verification. V1–V14 remain unchanged from the WIP commit.
V14 extends the terminal state/event constraints and three existing workflow
functions to recognize signed HR finalization while retaining earlier submission
and approving-authority guards.
It adds immutable HR challenges/certifications, an event evidence link, indexes,
and deferred consistency checks.

V15 initializes guards for existing accounts and creates them for new accounts.
Ledger insertions advance the guard in the same transaction, including rollback;
existing account and ledger evidence is not rewritten. A populated V14-to-V15
migration test covers existing accounts, new accounts, posting and rollback.

The stable deduction key is source `HR_FINALIZATION` plus application UUID. A
global unique index protects that key across accounts, alongside the existing
account/source/reference uniqueness. Certification is unique per application,
challenge and transaction. Database checks require the deduction account's employee
and leave type, exact amount, actor, date, route, revision, signed calculation,
balance snapshots and workflow event to agree with the finalized application.
An orphan deduction or unsigned `FINALIZED` transition cannot commit.

Retries and competing requests can commit at most one certification/deduction.
Other attempts receive a conflict and require review; writes are not automatically
retried. Existing ledger rows and all certification/signature evidence are immutable.
Subsequent employee, schedule, calendar or authority changes do not rewrite them.
Administrative adjustments remain separate audited ledger operations under their
existing rules; this milestone does not change those rules.

## Employee result

The existing application page shows `Finalized`, certified charge, signing date,
balance before/after, ledger transaction reference, current leave balances and
finalization history. The submitted estimate remains visible separately.

## Verification

Completed September 15, 2026 using Java 21, Maven 3.9.6 and isolated PostgreSQL
17.11. `mvn -B -Ddebug=false -Pintegration clean verify` returned **BUILD SUCCESS**:

- **617 passing tests: 237 unit/MVC + 380 PostgreSQL integration cases.**
- **0 failures, 0 errors, 0 skips.** All 559 preceding cases remain covered.
- HR coverage: 56 workflow cases, the V14 migration case and the V15 upgrade case.
- The unchanged deterministic stale-balance test passes with V15: an adjustment
  committed after the finalizer's snapshot leaves 0.750 credits, and finalization
  rolls back without deduction, certification, status change or success audit.
- Existing concurrent-adjustment idempotency and all prior workflow tests pass.
- Fresh V1–V15 migration and populated V14-to-V15 upgrade pass. The V13 and V14
  milestone tests remain pinned to their respective targets with original assertions.
- Executable `target/hrmis-0.0.1-SNAPSHOT.jar` was rebuilt from clean output;
  its Spring Boot launcher, application entry point and V14/V15 resources were checked.
- WIP and final diff review completed; `git diff --check` passes.

The full verification log is ignored at `.tools/hr-full-verify.log`; XML reports
are in `target/surefire-reports` and `target/failsafe-reports`. Follow-up changes
have not been committed.

All fixtures are fictional. Repository-local tools, credentials, logs and build
output remain ignored. No production data, deployment or packaged-JAR browser
smoke test is claimed.

## Next milestone

Official CSC Form No. 6 PDF, remaining attachments/notifications, then production
hardening, UAT and deployment. Attendance remains outside scope until leave
management is production-ready.
