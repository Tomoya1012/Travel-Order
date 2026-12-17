# F02/F03 verification

Verification resumed 2026-09-17 at WIP commit `7c7efa4`. The pre-F02/F03
checkpoint is `413606d` (713 passing tests). This follow-up preserves the WIP
implementation and changes documentation only; it does not create a commit.
No migrations were added; V1-V18 are unchanged.

## Result

| Suite | Existing | New | Final distinct tests | Failures/errors/skips |
|---|---:|---:|---:|---|
| Unit/MVC | 241 | 11 | 252 | 0/0/0 |
| PostgreSQL integration | 472 | 31 | 503 | 0/0/0 |
| Total | 713 | 42 | 755 | 0/0/0 |

New cases: LoginAttemptThrottleTest 7, EmergencyRecoveryRunnerTest 4,
EmergencyRecoveryIT 13, LaunchScopeIT 18. Existing test cases were retained.
Assertions in EmployeeLeaveApplicationIT, ApprovingAuthorityWorkflowIT and
HrCertificationIT were updated for the expressly requested early restrictions;
rollback-only legacy fixtures retain HR defense-in-depth coverage.

The resumed offline `-Pintegration clean verify` run completed on 2026-09-17 at
08:28:46 Asia/Manila with BUILD SUCCESS: 252 unit/MVC and 503 PostgreSQL cases,
with zero failures, errors or skips. Its XML reports contain 755 distinct cases.
The earlier 754-case run plus one later regression is superseded by this complete
755-case clean run; no tests were added or changed during resumed verification.

The focused run passed 11 unit and 31 PostgreSQL cases (42 total), including real
non-web recovery startup and invalid-configuration pending-issues reporting.
These 42 cases are included in the full total, not counted twice. Evidence is in
ignored `.tools/f02-f03-focused-confirmed.log` and
`.tools/f02-f03-full-verification.log`. Initial database connection failures were
resolved by starting the existing loopback test instance and correcting the
test-process port; no production-code change was needed.

Fresh Flyway schemas migrated successfully through V18. Existing populated
upgrade tests also passed; this batch requires no new upgrade path.
Both final Maven runs ended BUILD SUCCESS. The full clean run rebuilt the
executable JAR. Its manifest identifies Spring Boot JarLauncher and
gov.lgu.hrmis.HrmisApplication, and it includes F02/F03 classes and V1-V18.
`git diff --check` passed.

Intended files were reviewed for credentials, private employee data and generated
artifacts. Emergency material is generated randomly in tests; account fixtures
are fictional. No real secrets, logs, tools, downloads or build artifacts are
included in the changes.

## Behavior and limits

F02 uses an explicitly enabled, non-web maintenance profile, independent protected
32-byte secret material, an exact enabled HR/Admin account UUID and expected
credential version. Recovery resets lockout, requires password change, invalidates
old sessions and audits atomically without role changes. Material is rotatable;
the documented procedure requires stopping the normal node and rotating after use.

Login protection admits 10 attempts per username/source pair and 120 per socket
source in one-minute windows, with at most 10,000 retained windows. Forwarded
headers are ignored, rejection is generic, and existing lockout audits remain.
Success clears only its pair; committed password changes clear only the target's
pairs. Restart clears the in-memory throttle, not persistent lockouts. Multiple
instances would require shared throttling.

F03 blocks abroad VL and requested commutation before applicant signing, and
unpaid allocation/other particulars before approval. Ordinary domestic VL and
supported retrospective SL remain conditional on existing evidence/configuration.
The HR/Admin pending report surfaces unavailable routes and changed calculation
facts without mutating history or inventing transitions. Finalization compares
canonical signed/current calculation facts and retains unsupported-case checks.

See [recovery procedure](F02_EMERGENCY_RECOVERY.md) and
[supported launch matrix](F03_SUPPORTED_LAUNCH_SCOPE.md) for exact rules.

HR decisions remain: evidence/process for abroad leave and commutation; unpaid or
partial approvals and particulars; reassignment/cancellation/reapproval after
authority or calculation changes; compatible same-date partial leave policy.
Recommended next milestone: HR/operations approval of the documented launch scope
and recovery procedure before planning acceptance/cutover work.

Suggested verification commit: `docs: record final F02/F03 verification results`

## Files changed during resumed verification

- `docs/F02_F03_VERIFICATION.md`
- `readme.md`

Production code, tests and migrations remain unchanged from `7c7efa4`.

## Implementation files already in the WIP commit

- `docs/ACCOUNTS.md`
- `docs/APPROVING_AUTHORITY_WORKFLOW.md`
- `docs/F02_EMERGENCY_RECOVERY.md`
- `docs/F02_F03_VERIFICATION.md`
- `docs/F03_SUPPORTED_LAUNCH_SCOPE.md`
- `docs/HR_CERTIFICATION_FINALIZATION.md`
- `docs/LEAVE_APPLICATION_FOUNDATION.md`
- `src/main/java/gov/lgu/hrmis/identity/bootstrap/EmergencyAccountRecovery.java`
- `src/main/java/gov/lgu/hrmis/identity/bootstrap/EmergencyRecoveryRunner.java`
- `src/main/java/gov/lgu/hrmis/identity/service/AccountWriter.java`
- `src/main/java/gov/lgu/hrmis/leave/application/ApprovingAuthorityWriter.java`
- `src/main/java/gov/lgu/hrmis/leave/application/CalculationContinuity.java`
- `src/main/java/gov/lgu/hrmis/leave/application/HrCertificationService.java`
- `src/main/java/gov/lgu/hrmis/leave/application/LeaveApplicationService.java`
- `src/main/java/gov/lgu/hrmis/leave/application/PendingLeaveIssuesController.java`
- `src/main/java/gov/lgu/hrmis/leave/application/PendingLeaveIssuesService.java`
- `src/main/java/gov/lgu/hrmis/leave/application/SupportedLaunchScope.java`
- `src/main/java/gov/lgu/hrmis/security/LoginAttemptThrottle.java`
- `src/main/java/gov/lgu/hrmis/security/LoginThrottleFilter.java`
- `src/main/java/gov/lgu/hrmis/security/SecurityConfiguration.java`
- `src/main/resources/templates/applications/pending-issues.html`
- `src/main/resources/templates/approving-authority/detail.html`
- `src/main/resources/templates/fragments/layout.html`
- `src/test/java/gov/lgu/hrmis/identity/EmergencyRecoveryRunnerTest.java`
- `src/test/java/gov/lgu/hrmis/persistence/ApprovingAuthorityWorkflowIT.java`
- `src/test/java/gov/lgu/hrmis/persistence/EmergencyRecoveryIT.java`
- `src/test/java/gov/lgu/hrmis/persistence/EmployeeLeaveApplicationIT.java`
- `src/test/java/gov/lgu/hrmis/persistence/HrCertificationIT.java`
- `src/test/java/gov/lgu/hrmis/persistence/LaunchScopeIT.java`
- `src/test/java/gov/lgu/hrmis/security/LoginAttemptThrottleTest.java`
