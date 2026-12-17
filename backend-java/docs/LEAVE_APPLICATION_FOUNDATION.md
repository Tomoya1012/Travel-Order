# Employee leave application foundation

Completed checkpoint `2e13d94`: 441 passing tests (237 unit/MVC + 204 PostgreSQL),
zero failures/errors/skips, V11 verified from clean schemas, executable JAR BUILD
SUCCESS. Evidence: `.tools/application-build.log` and the checkpoint XML reports.
Subsequent workflow changes are documented in `DEPARTMENT_HEAD_WORKFLOW.md`.

## Starting state and scope

Started from the completed work-time/CSC checkpoint `c80d2ab`, with 392 existing
tests and migrations V1-V10. The pre-existing uncommitted reverification note in
`WORK_TIME_CSC_FOUNDATION.md` was preserved. This milestone implements employee
intake through **DRAFT -> PENDING_DEPARTMENT_HEAD**, and stops there.

## IMPLEMENTED AND VERIFIED

### Application aggregate and state

`leave.application` contains the JPA `LeaveApplication`, explicit applicant
form/enums, ownership guard, transactional draft service, signing facade/internal
submission writer and history service. The current enum and database allow only
the two implemented states. Future transitions require explicit service actions
and an additive migration; they cannot be reached by posting a status field.

An application has an immutable random UUID reference (`LA-` plus 32 hexadecimal
characters), employee owner and creating account. Drafts hold explicit Form 6
fields, inclusive dates and an optional half/full partial date. Optimistic versions
reject stale edits. No mutable leave balance is introduced.

Submitted calculation output is retained as a JSONB **result snapshot**, with
typed Java deserialization. Applicant inputs are ordinary relational columns,
not an unvalidated JSON form. Storing the serialized result as a String avoids
Hibernate treating decimal JSON-node copies as later changes to the immutable row.

### Official Form 6 source and applicant fields

Source inspected on 2026-09-14:
[CSC Form No. 6, Revised 2020, Annex A to MC 5, s. 2021](https://csc.gov.ph/downloads/category/298-mc-no-05-s-2021-amendment-to-omnibus-rules-on-leave-csc-mc-no-41-s-1998-as-amended?download=2331:cs-form-no-6-revised-2020-application-for-leave-secured).

Page 1 fields 1-5 supply department, name, filing date, position and salary.
Section 6.A uses the configured VL/SL type. Section 6.B captures Vacation Leave
location (within the Philippines/abroad) or Sick Leave setting (hospital/outpatient)
and illness. Section 6.C uses inclusive dates and computed working-day fractions.
Section 6.D captures requested/not-requested commutation. Optional remarks are
separate. Incompatible VL/SL detail fields block submission.

The reverse-side instructions identify advance-filing guidance and supporting
documents. See the safe restrictions below. No travel authority, commutation
decision or legal entitlement is inferred merely from applicant selections.

Other leave types, monetization and terminal leave need explicit validated detail
models and rules in later work. Section 7 certification, recommendation and decision
fields, official receipt stamp, agency header/address and finalized PDF layout
remain future workflow/document responsibilities.

### Drafts, ownership and employee reads

Only an authenticated account holding EMPLOYEE and linked to an active employee
may use `/my/leave`. Persisted enabled/locked/password-change state, credential
version and role are checked in services, including direct service calls.
Writes lock the account using existing account-administration lock ordering, then
refresh/lock the employee. No browser field selects the employee owner.

Draft create/edit uses an allowlisted validated DTO. Incomplete drafts may omit
dates/type/details; invalid supplied ranges, precision or partial-day combinations
are rejected. Owners can delete drafts; the deletion is audited and unused signing
challenges cascade. Submitted applications, signatures, routes and history cannot
be updated/deleted through ordinary application operations or ordinary direct SQL.

Other employee IDs return not found for application reads/writes/downloads.
HR/System Admin have no implicit employee impersonation. Accounts with an explicit
EMPLOYEE role may use their own linked record.

The existing HR-only `LeaveCalculationService` retains its permissions.
Its deduction read path delegates to `LeaveDeductionPreviewReader`, which permits
HR or the authenticated owner only. It uses the existing ledger repository's
balance query. `WorkingTimeCalculator` remains an administrative facade;
`WorkingTimeEngine` shares the existing per-date algorithm with scoped employee
reads. No CSC formula or table was rewritten. Employee preview calls do not use
an impersonated HR authentication.

### HR readiness and calculation preview

The CSC foundation required HR confirmation of ordinary VL/SL eligibility,
ordinary calendar treatment and calendar coverage. Employees must not assert
these HR facts themselves. The small HR-only `IntakeReadinessService` records
a verified employee/coverage period/source and a fingerprint of active official
calendar records, including surrounding weekly context. HR can revoke a record;
its evidence cannot be edited or reactivated. A new verification supersedes it.

Calendar additions, changes and cancellations in the verified context invalidate
the fingerprint for future previews/submissions. This is preparatory verification,
not the later Section 7 HR certification action. It does not post credits.
A verification source is an HR assertion requiring operational review, not proof
that the software determined an employee's legal eligibility.

Application previews reuse the shared work-time engine, existing CSC deduction
policy and ledger balance query. Working days are summed independently using one
day per scheduled working date or the selected half day. Credit charges use the
existing minute/policy calculation; a compressed full date can therefore show
1.000 working day and 1.250 credits. Holiday/weekend exclusions follow the effective
schedule and official calendar. Missing amounts remain unknown, not zero.

Repeated preview reads do not change applications, ledger rows or audit history.
Submitted views deserialize the stored preview instead of recalculating against
live employee or calendar records. A preview is neither a balance reservation nor
an approval.

### Exact submission gates

Submission is blocked for:

- Incomplete or inactive/unsupported leave type, date range or conditional Form 6 details.
- Missing commutation selection, missing salary needed for the historical form,
  missing verified opening balance or a range before that opening.
- Missing/revoked/stale HR readiness, missing/ambiguous/unconfirmed schedule,
  unresolved compressed-week/holiday facts or any incomplete calculation.
- No chargeable working dates, or a negative projected balance. Insufficient-credit
  handling is a conservative intake restriction pending HR policy; no LWOP,
  fallback type or permanent legal denial is invented.
- Sick Leave ending today/in the future, or an inclusive range longer than five
  calendar days. This conservatively routes potentially documentary cases to HR
  until medical certificate/affidavit intake exists; the calendar-day test is a
  software restriction, not an interpretation that CSC always counts calendar days.
- A range of thirty calendar days or more, pending accountability-clearance intake.
- Missing/ineligible Department Head, self-routing without an alternate policy,
  changed routing during the transaction, stale draft/challenge/employee/calculation,
  invalid password or missing/invalid signature.

Vacation Leave filing within five days raises guidance, rather than inventing an
absolute deadline where the form says whenever possible. Travel authority for
abroad requests requires an unavailable evidence workflow, so applicant signing is
now blocked. Requested commutation is also blocked. See the current
[supported launch-scope matrix](F03_SUPPORTED_LAUNCH_SCOPE.md).

### Fresh applicant electronic signature

POSTing the review/sign action creates a ten-minute random challenge tied to
application, actor, application version, credential version and an intent digest.
The digest covers the calculated preview, employee version and business date.
Changing the draft, calculation/balance or relevant employee facts requires
review and a fresh signing action.

A same-origin JavaScript canvas captures a fresh 600x200 drawing. It submits PNG
bytes as multipart content, not a large base64 text field or a reusable profile
signature. The server checks type, PNG structure, dimensions before decoding,
100 KB size and nonblank ink. It decodes/re-encodes to remove supplied metadata,
stores canonical bytes in PostgreSQL BYTEA, and records SHA-256, signer, action,
timestamp and challenge. PostgreSQL independently checks the stored byte hash.
Original filenames are ignored; they never determine a path or a download name.
No external signature file survives a rolled-back transaction.

Multipart limits are 100 KB/file, 150 KB/request, with bounded in-memory buffering.
Only the application submit endpoint consumes the signature upload. Downloads
require ownership, use a fixed PNG content type/name and Cache-Control no-store.
The existing CSP is preserved; JavaScript is a local external asset.

This is an **electronic signature**, not PKI. The protocol binds a drawing and
fresh password confirmation to an action; it cannot prove a human did not replay
a previously obtained drawing through a custom client. Legal acceptance,
accessibility alternatives and stronger identity assurance require LGU review.

### Password confirmation and atomic submission

The public signing facade first checks ownership, validates the bounded image
and uses existing `AccountAuthenticationService.confirmPassword`. Confirmation
has its own committed transaction, preserving existing failed-attempt lockout and
reauthentication audit semantics. It stores no supplied password and compares
the confirmed identity/credential version with the session.

The internal writer then performs a single repeatable-read submission transaction:
ordered actor/approver account locks; employee and draft locks; challenge checks;
server recalculation and readiness; effective own-department authority resolution;
employee/type/calculation snapshots; signature; route; two workflow events;
three application audit events; commit. Failures leave DRAFT with no partial
submission artifacts. A reauthentication success remains a truthful password
confirmation event if the later application transaction fails; it is not a
submission-success record.

Department Head resolution reuses `SigningAuthorityService` through a narrow
`resolveOwnDepartmentHead()` method. Arbitrary department/date resolution remains
HR/System Admin only. Routing uses the configured business filing date and stores
authority assignment/version, approver account/display name, department, time and
stage. Later assignment changes cannot silently replace that route.

Concurrent writes serialize/raise a retryable conflict. Unique constraints ensure
one signature and route, one use of a challenge and one event of each submission
action per application. A completed same-challenge retry returns the existing
application without rerouting, even after an authority change. No future stage
action is exposed.

### Historical facts and database safeguards

At submission, employee number, separate name parts, department ID/name, position
title and salary are snapshotted, along with leave type code/name and filing date.
Drafts display current records. Submitted display and future document data remain
stable after employee transfer, rename, position/salary changes or calendar changes.

V11 adds:

- `leave_applications`
- `leave_intake_clearances`
- `leave_signing_challenges`
- `leave_applicant_signatures`
- `leave_application_routes`
- `leave_application_events`

UUID foreign keys, unique references/artifacts/events, owner-history/routing
indexes, checked states/dates/amounts, and optimistic application versions provide
structural safeguards. Deferred triggers require complete signature/route/history
at commit and reject orphan submission artifacts. Submitted rows and operational
history reject updates/deletes/truncates. Draft ownership/reference is immutable.
All V1-V10 files remain unchanged.

### Audit and UI

Draft creation, updates and deletion record minimal reference/version metadata.
Submission, applicant signing and routing record immutable audit events in the
application transaction. Medical/location text, passwords and signature bytes are
not copied into generic audit payloads. HR readiness verification/revocation is
audited. Simple previews and history reads do not create application audit events.

Screens/routes:

| Route | Purpose |
| --- | --- |
| GET `/my/leave` | Own balances and applications/status |
| GET/POST `/my/leave/new` | Create/save own draft |
| GET `/my/leave/{id}` | Review, preview or submitted historical status |
| GET/POST `/my/leave/{id}/edit` | Edit own draft |
| POST `/my/leave/{id}/delete` | Delete own draft |
| POST `/my/leave/{id}/sign` | Fresh review/sign challenge screen |
| POST `/my/leave/{id}/submit` | Password-confirmed signed submission |
| GET `/my/leave/{id}/signature` | Owner-authorized immutable PNG |
| GET/POST `/leave-intake-readiness` | HR prerequisite verification |
| POST `/leave-intake-readiness/{id}/revoke` | HR revocation |

The existing home/navigation links lead employees to their balances, drafts and
history. All writes retain CSRF protection. No Department Head action buttons
exist in this milestone.

### Test and build evidence

New `SignatureImageTest` covers normalization/hash, rejected formats, missing,
oversized, malformed, wrong-dimension and blank input.

New `EmployeeLeaveApplicationIT` covers own drafts/edits/deletion, stale versions,
forged identity/status/calculation fields, other-employee/direct-URL denial, role
restrictions, disabled accounts, Form 6 conditions, all supported detail settings,
commutation, partial days, weekends/holidays, compressed schedule transitions,
zero/negative projections, missing readiness/schedules, unchanged previews,
expired/changed challenges, password lockout, successful signed multipart
submission, CSRF, missing authority, audit rollback, concurrent/double submission,
historical snapshots and direct SQL immutability/completeness.

Focused result: **49 new cases passed (10 unit + 39 PostgreSQL)** with zero failures,
errors or skips. Final full regression/build result is recorded below after completion.
The original 392 test sources are unchanged. All test people, signatures, locations,
medical descriptions and verification references are fictional.

## NOT YET IMPLEMENTED

Department Head recommendation/return/reject; Mayor/Vice Mayor decisions;
Section 7 HR certification; finalized deduction; official Form 6 PDF; notifications;
document attachments; withdrawal/cancellation/returned editing; production deployment.
No attendance, QR, payroll or accrual scheduler work is included.

## REQUIRES HR / LEGAL / POLICY CONFIRMATION

| Question | Affected behavior/source | Safe current behavior |
| --- | --- | --- |
| Is this electronic-signature process accepted for the LGU's official filing? | Form 6 applicant signature; legal equivalence is not established by an image/hash | Capture evidence and password confirmation; no PKI/legal-compliance claim. Complete legal/UAT review before production adoption. |
| How should medical certificates/affidavits and actual return dates be established? | Form 6 reverse, item 3 | Restrict to retrospective SL ranges of at most five calendar days; block other cases pending document intake. |
| Which accountability/travel clearances must be attached or checked? | Form 6 reverse, item 1 and starred footnote | Block ranges >=30 days and abroad signing until the evidence process is implemented. |
| What action is permitted with insufficient credits? | Existing CSC foundation's unresolved finalization policy | Keep negative preview, block intake, do not convert or deduct. |
| What employee categories and holiday exceptions are eligible? | Existing versioned CSC policy and ordinary-calendar restrictions | Require HR readiness evidence; unsupported schedules/regimes remain incomplete. |
| How should special leave types and commutation be approved? | Form 6 sections 6.A/6.B/6.D and future actions | Only VL/SL intake; retain requested commutation in drafts but block signing. |
| What is the alternate route when the applicant is the Department Head? | Local routing policy | Block self-routing; do not invent delegation. |
| What retention, privacy, accessibility and operational signature controls are required? | Sensitive applicant details and electronic evidence | Owner-only access, bounded PNG storage, immutable history; policy/production review still required. |

## Known limitations and next milestone

Only one half/full partial date is exposed in intake. Range limit remains 366 days,
with stricter documentary submission gates above. Calendar readiness cannot prove
a missing holiday declaration was correctly excluded; HR verifies that coverage.
No reservation prevents distinct applications requesting overlapping dates or
spending the same balance; later workflow/finalization must revalidate and apply
the approved overlap/credit policy. Application lists are currently unpaginated.

The signature drawing UI requires JavaScript and a pointing/touch device; an
accessible assisted-signing alternative needs an approved policy. Production TLS,
backup/restore, retention, load testing, upload review, legal acceptance and UAT
remain deployment prerequisites rather than implemented workflow actions.

**Exact next milestone:** Department Head Recommendation, fresh Department Head
electronic signature/password confirmation, and reject/return handling, using
the frozen routed context. Do not combine it with Mayor/HR/finalization work.
