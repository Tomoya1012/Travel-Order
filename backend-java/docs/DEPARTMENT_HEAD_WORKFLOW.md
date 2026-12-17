# Department Head workflow

## Repository checkpoint and scope

Started from clean commit `2e13d94` (`milestone`). The employee application aggregate,
V11, secure applicant signing and 441 passing tests were present. Existing XML
reports and `.tools/application-build.log` confirmed 237 unit/MVC + 204 PostgreSQL
cases, zero failures/errors/skips and executable JAR BUILD SUCCESS. No baseline
rerun or reimplementation preceded this work. The stale README and missing final
checkpoint note in `LEAVE_APPLICATION_FOUNDATION.md` were corrected first.

This milestone implements the Department Head stage and stops at
`PENDING_APPROVING_AUTHORITY`. Attendance remains outside this milestone.

## Official basis and local interpretation

Inspected on 2026-09-14: [CSC Form No. 6, Revised 2020, Annex A to MC 5, s. 2021](https://www.csc.gov.ph/downloads/memorandum-circulars/category/298-mc-no-05-s-2021-amendment-to-omnibus-rules-on-leave-csc-mc-no-41-s-1998-as-amended?download=2331:cs-form-no-6-revised-2020-application-for-leave-secured).

Page 1 section **7.B RECOMMENDATION** has **For approval** and **For disapproval
due to**, with an authorized officer signature. Sections 7.C/7.D separately record
the authorized official's decision. Consequently, this implementation preserves a
negative recommendation and routes it onward; it never treats the Department Head
recommendation as a final rejection. Recommendation choice, reason, actor, signing
time and immutable signature bytes/hash are stored for later Form 6 generation.

The form does not identify the local Department Head by role, choose Mayor versus
Vice Mayor, or prescribe this electronic return/resubmission procedure. Assigning
7.B to the routed Department Head follows this project's requested LGU workflow.
Return for correction is an internal workflow action, not a third printed 7.B
checkbox. It requires remarks, password confirmation and a fresh signature under
the conservative policy implemented here. HR must confirm that local procedure.

## IMPLEMENTED AND VERIFIED

### Transitions and routing

| Current state / action | Result |
| --- | --- |
| Pending Department Head / For approval | Signed recommendation + executive route + Pending Approving Authority |
| Pending Department Head / For disapproval | Signed negative recommendation and reason + executive route + Pending Approving Authority |
| Pending Department Head / Return for correction | Signed return and required reason + Returned for correction |
| Returned for correction / Employee resubmits | New immutable submission revision, fresh applicant signature, recalculated preview and newly resolved Department Head route |

Executive resolution uses the existing effective-dated `SigningAuthorityRepository`
and the business clock (Asia/Manila). For **each** of MAYOR and VICE_MAYOR, it uses
active department-scoped assignments, falling back to LGU-wide assignments only
when no effective scoped assignment of that type exists. These are the existing
signing-authority service's per-type scope/date semantics.

There must then be **exactly one** candidate across the two types. The system does
not infer executive/legislative office ownership, a default preference, delegation,
or seniority. A scoped Vice Mayor alongside a global Mayor is still ambiguous and
blocks routing. HR/System Admin must resolve the policy/configuration; no browser
field can choose the approver. An ineligible configured candidate does not trigger
fallback to another official. Disabled, locked, password-change-required or
role-ineligible accounts fail closed. Applicant/Department Head self-routing to
the executive stage is blocked pending alternate-authority policy.

The immutable route stores application/revision, authority assignment ID/version,
official type, assignee ID and username, application department and routing time.
For a global official, `department_id` retains the application's department context.
Future changes to assignments do not update this route.

### Authorization, UI and signatures

URL and method security require DEPARTMENT_HEAD. `FoundationActor` also rechecks
the persisted enabled/unlocked/password-change state, credential version and role.
The current revision's snapshotted Department Head route must name that account.
Generic Department Head role alone is insufficient. HR/System Admin have no
implicit override; an account needs the explicit Department Head role **and** route.
Writes additionally require Pending Department Head and the reviewed version.
Retiring an assignment does not silently reroute an existing submission; disabling
or removing the routed user's role prevents action until an approved operational
resolution exists.

The inbox contains only that account's pending routes, with reference, employee,
office/position, leave type/dates, working days, estimated charge and submission
time. It omits salary, medical details and signature images. The detail screen
shows the immutable submitted facts, calculation and warnings, applicant signature
and signing time, and durable workflow events. It never recalculates a head's
review from current employee, schedule or calendar configuration. A returned
application's edited values do not replace the head's submitted-facts view.

The explicit action DTO allowlists version, decision and remarks (maximum 1,000
characters). Remarks are required for return and negative recommendation, optional
for approval. Thymeleaf escapes them. A POST creates a ten-minute immutable signing
challenge binding actor, credentials, application/revision/version, action and
remarks. The confirmation screen displays that fixed intent. Commit accepts the
challenge, current password and signature only; forged decision/status/approver
fields do not change the server's intent.

Every action, including return, uses the existing `SignatureImage` validator:
bounded PNG input, normalized 600x200 image, visible ink validation, and SHA-256
integrity. The action stores immutable PNG, hash, dimensions, actor, stage, time,
challenge and original route. There is no profile-signature lookup or plaintext
password storage. This is an **electronic signature**, not PKI signing. A challenge
binds signing intent; it does not prove a person physically drew different pixels
or establish legal equivalence by itself.

### Corrections and historical stability

V12 backfills each V11 submission into `leave_submission_revisions` as revision 0.
Each submission transition captures the entire relational application row as an
immutable JSONB snapshot. This includes applicant fields, employee facts, salary,
leave-type labels, dates and the full calculation result. Signatures/routes/events
are unique within a submission revision; prior V11 evidence is not edited.

Returned applications retain their reference, original historical columns and all
evidence. Only the original applicant DTO fields may be corrected; incomplete
corrections may be saved, but they cannot pass submission gates. Returned records
cannot be deleted or converted back to ordinary deletable drafts. Employee previews
use the current correction values and are labelled separately from preserved
submissions. Resubmission uses the same existing readiness, document, balance,
calculation and fresh-signing gates, increments the revision, captures current
employee/calculation facts and resolves a new Department Head route intentionally.
Expired/stale challenges and original applicant signing challenges cannot authorize
the corrected submission. Old applicant signatures remain separately downloadable
by their owner alongside each preserved submission.

Events preserve actor, action, stage, time, revision, remarks and signature/route
references. They are ordered by revision/time and action sequence when the clock
timestamps tie. Employee status/history displays friendly labels and return reasons.
Original V11 events retain their original columns and can be correlated to their
revision-0 signature/route; new events include explicit foreign-key references.

### Transactions, audit and concurrency

`DepartmentHeadSigningService` confirms passwords through the existing
`AccountAuthenticationService`, preserving its independent lockout/failure auditing.
The internal writer runs a SERIALIZABLE transaction, uses account locks in existing
administration order, an application row lock and an authority row lock/recheck.
It also takes a shared lock on V7's signing-authority guard, which every assignment
insert/update changes. This detects stale authority snapshots and prevents a new
competing assignment from committing unnoticed during recommendation/routing.
It atomically writes action/signature, recommendation event, executive routing,
next-state change and all workflow success audits. Missing/ambiguous routing and
database/audit failures roll back every workflow artifact. Return needs no executive
route. Resubmission retains the existing atomic submission transaction.

Audit success actions include each recommendation/return, executive routing,
Department Head signing and employee resubmission/applicant signing. Generic audit
payloads contain references/IDs, revision and integrity hash, not remarks, illness,
signature bytes or passwords. Failed password confirmation follows existing
authentication auditing; no false workflow-success audit survives rollback.

Concurrent actions, competing return/recommendation, stale versions and repeated
HTTP commit requests cannot create multiple decisions for one revision. A repeated
Department Head commit gets a conflict requiring reload; it is not silently retried
as a new action. Existing employee retries remain idempotent for the same current
revision/challenge. PostgreSQL serialization conflicts surface through the existing
409 handler; the user reviews and signs again where necessary.

V12 preserves V1-V11 unchanged. It adds revision keys, immutable snapshot/challenge/
action tables, foreign keys, per-revision uniqueness, state checks, immutable history
and no-truncate triggers, current-stage artifact checks, signed transition completeness
checks and pending-inbox indexes. Ordinary SQL cannot update submitted facts, delete
history, insert an orphan Department Head action or advance an unsigned application.
As with existing safeguards, a privileged database owner can change schema/triggers;
production database privileges remain an operational responsibility.

No writer added here depends on the leave transaction repository or credit-posting
service. Tests compare all ledger rows, including IDs/amounts/types, before and after
positive/negative recommendation, return, correction/resubmission, routing failures,
audit failures and races. Since balances are derived from those rows, these actions
neither deduct/reserve credits nor create accrual/adjustment transactions.

### Routes and screens

| Method / route | Purpose |
| --- | --- |
| GET `/department-head/leave` | Routed pending inbox |
| GET `/department-head/leave/{id}` | Stored submission and workflow review |
| POST `/department-head/leave/{id}/sign` | Validate action and create fixed signing challenge |
| POST `/department-head/leave/{id}/commit` | Password-confirmed signed action |
| GET `/department-head/leave/{id}/signature` | Routed applicant PNG, no-store |
| Existing `/my/leave/{id}` and edit/sign/submit routes | Employee status, correction and resubmission |
| GET `/my/leave/{id}/revisions/{revision}` | Owner-only preserved submission |
| GET `/my/leave/{id}/revisions/{revision}/signature` | Owner-only historical applicant PNG, no-store |

All writes retain CSRF protection; no JPA entity is bound from browser input. New
navigation links use the existing `AccountAccess` pattern. There are no executive
decision controls or HR certification/finalization endpoints.

### Verification evidence

Focused verification passed **103 cases** (10 existing signature-validator unit
cases, 39 existing employee-application PostgreSQL cases and 54 new Department Head
PostgreSQL cases), with zero failures/errors/skips and BUILD SUCCESS.
Final offline `-Pintegration verify`: **495 tests passed** (237 unit/MVC + 258
PostgreSQL), **0 failures, 0 errors, 0 skips**, executable JAR **BUILD SUCCESS**.
All 441 existing tests are preserved; 54 new cases were added. V1-V12 applied
successfully from clean, randomly named PostgreSQL 17 schemas for the integration
classes. The final run includes the authority-guard locking and UI refinements.
Evidence: `.tools/department-head-build.log`, `target/surefire-reports`, and
`target/failsafe-reports`. The executable artifact is
`target/hrmis-0.0.1-SNAPSHOT.jar`; its manifest uses the Spring Boot JarLauncher and
its archive includes V12, the new services and the Department Head screens.

Final review: `git diff --check` passed; existing test sources and V1-V11 are
unchanged. Intended changes contain no private employee data, stored signature
files, credentials or downloaded CSC artifacts. `target`, `.tools` and logs remain
ignored. This milestone was committed as `43f723b`. No deployment or standalone
packaged-JAR browser smoke test is claimed; HTTP rendering is covered by MockMvc.
`DepartmentHeadWorkflowIT` uses fictional data and real PostgreSQL transactions,
Flyway migrations, MVC rendering, password verification and competing threads.
Its 54 cases cover route-specific ownership and role/account restrictions;
positive and negative executive routing; missing, ambiguous, future, expired and
ineligible authority configurations; per-type scoped/global precedence; required
remarks and validated fresh signing; CSRF, escaped rendering and ignored forged
fields; repeat/stale/expired requests; signed return and new-head resubmission;
preserved revisions/signatures; audit and database rollback; competing actions and
authority retirement; SQL immutability/completeness/uniqueness; and unchanged ledger
contents throughout.
The 441 existing tests remain unchanged. Build output and local verification scripts
are ignored under `.tools`; test XML and executable JAR are ignored under `target`.

## NOT YET IMPLEMENTED

- Mayor/Vice Mayor decision action, HR certification and final CSC validation.
- Finalization, leave-credit deduction and insufficient-credit finalization policy.
- Official finalized Form 6 PDF, notifications and attachment/document completion.
- Deployment, production security/retention hardening, backup/restore verification and UAT.

## REQUIRES HR / LEGAL / POLICY CONFIRMATION

- Which local officer fills section 7.B and the LGU's exact order of certification/decision.
- The approved Mayor versus Vice Mayor jurisdiction, alternate signatories and disabled-route recovery.
- Legal acceptance of captured electronic signatures and their retention/accessibility requirements.
- Signed return, correction/resubmission procedures and any local variation.
- Existing leave intake limitations, documentary requirements and later final credit policies.

## Known limitations and next milestone

The pending inbox is currently unpaginated, consistent with the existing employee
lists. No separate processed inbox is provided; the current routed head can revisit
the detail URL after acting, until a later submission routes to another account.
Inactive routed accounts need an HR-approved recovery procedure; the application
never silently substitutes another head. Signature capture still needs JavaScript
and a pointing/touch device. Production TLS, legal acceptance, load/accessibility
testing, notification delivery and UAT are not established by the automated tests.

**Exact next milestone:** Mayor/Vice Mayor Decision with fresh electronic signature,
current-password confirmation, approve/disapprove and routing to HR certification.
Keep final HR certification, finalization/deduction and official PDF as later milestones.
