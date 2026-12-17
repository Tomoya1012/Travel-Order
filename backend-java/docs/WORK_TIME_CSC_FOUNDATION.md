# Work time and CSC calculation foundation

Resume review: 2026-09-11, starting from clean commit `1f415e7` (`phase 1 v1`).
This extends [the immutable leave-credit foundation](LEAVE_FOUNDATION.md).

## Repository findings

The starting commit already contained the business clock, schedules and assignments,
V8/V9, calendar, working-time calculator, CSC policy, preview services/screens,
178 CSC policy cases and 47 new PostgreSQL cases. The reported pending preview
tests were present. No prior test/build logs or new milestone handoff were retained;
the README still described the earlier 157-test milestone.

The first fresh focused PostgreSQL run found four failures and one error: committed
holiday fixtures leaked between `LeaveCalculationIT` methods. The resume fixes
this by cancelling each test's own holidays through the audited service after its
assertions. It does not delete calendar history or wrap preview services in a test
transaction that could hide writes.

Direct inspection of the official scan found one shared transcription error:
Table III, 4.5 present / 25.5 LWOP, is **0.187**, not 0.188. Both the policy literal
and independent CSV expectation were corrected. No other table entry was changed.
The resume also blocks inactive assignment expansion, checks the whole weekday
context before compressed holiday reversion, adds missing-input/ledger assertions,
and corrects rule attribution (Resolution 2600838 amends MC 6, **2022**, not 2026).

## IMPLEMENTED AND VERIFIED

### Architecture and business time

Spring MVC/Thymeleaf controllers bind allowlisted form DTOs. `work.schedule` and
`work.calendar` persist configuration through transactional, audited services.
`WorkingTimeCalculator` resolves dated facts; `leave.calculation.policy` contains
versioned decimal policy; accrual and deduction calculators interpret explicit
facts; `LeaveCalculationService` combines those results with ledger balances.

The injected `Clock` uses `hrmis.business-zone`, which must be **Asia/Manila**.
`HRMIS_BUSINESS_ZONE` defaults to that value; incompatible overrides fail startup
to preserve the database posting-date invariant. All production `LocalDate.now` calls use that clock:
signing-authority prospective checks, opening/adjustment date checks, current
balances and accrual-preview future-service checks. Technical audit/entity times
remain UTC-compatible `Instant`/PostgreSQL `TIMESTAMPTZ`; Hibernate JDBC uses UTC.
Tests fix UTC 16:30 at the Manila date boundary and prove independence from the JVM
default timezone, configuration override, invalid-zone rejection and inclusion of
a Manila-today opening while UTC is still yesterday.

### Schedules and history

Schedules contain code/name, approval reference, kind, active state, version and
weekday durations in whole minutes, with optional start/end times. Durations exclude
unpaid breaks. An approved compressed definition has exactly four Monday-Friday
workdays of 600 minutes each; unconfirmed definitions cannot produce complete
deduction calculations. Standard/flexible definitions permit configured days up
to eight hours; this does not establish part-time eligibility or actual service.

Assignments have inclusive start/end dates (null end is open-ended). Resolution
uses the assignment effective on each date, including historical/future periods.
Adjacent periods are allowed; overlapping active periods are rejected by PostgreSQL
under concurrent direct SQL writes. Assignment employee, schedule and start date
cannot be changed. End-date the old assignment and create a successor.

**Freeze strategy:** any assignment, including an inactive one, permanently freezes
its schedule's code/name/description, kind, approval reference and weekday facts.
Both the service and SQL triggers enforce this, sharing schedule-row locks with
assignment creation. Only the definition's active status may change. Inactive
definitions remain resolvable for existing assignments. New assignments cannot use
them; V10 also prevents extending/reactivating an existing assignment into an
inactive definition. Shortening/end-dating or cancelling remains possible.

Cancelling an assignment removes it from resolution for all dates; its row and
before/after audit remain. Historical recalculation uses current corrected
assignment/calendar records, not a replay of all past configuration versions.
No finalized leave application exists yet; future finalization must snapshot facts.

### Official calendar and working time

HR/System Admin configure national/LGU regular holidays, special non-working days,
local holidays and other full non-working days, with declaration reference,
optional announcement date, remarks, active state and version. No real holiday
dates are seeded or hard-coded. A partial unique index prevents two active entries
for the same scope/date. National and LGU entries may coexist and are shown together;
they exclude the date once. Cancellation retains the row; a replacement is allowed.

Precedence is deterministic: missing assignment -> incomplete facts; otherwise an
active calendar event -> holiday/non-working classification, then unscheduled day,
then working day. Calendar classification retains the original scheduled minutes
and all matching source references. Thus scheduled hours include holiday schedule
facts; they are **not** attendance hours or the final chargeable hours. Each result
provides an inclusive calendar-day count and per-date classifications/durations.
Working-day count is obtained from that breakdown. Leap days, weekend work,
holidays, missing schedules and within-range schedule changes are tested.

Requests are limited to 366 days. The surrounding Monday-Sunday context is also
resolved for compressed-week decisions, even outside the requested leave dates.

### Official source traceability

Sources were retrieved from CSC and inspected on 2026-09-11. The scanned tables
were read visually; test CSV values are literals, not generated by production code.

| Official source | Sections/pages actually used | Representation and limits |
| --- | --- | --- |
| [CSC MC 41, s. 1998](https://csc.gov.ph/phocadownload/userupload/irmo/mc/1998/mc41s1998.pdf) | Rule XVI section 1 (PDF p.7); section 27 (PDF pp.13-15) | Underlying ordinary annual VL/SL entitlement and computation framework. Use the amended 1999 tables below; do not use superseded employment-category provisions to infer eligibility. |
| [CSC MC 14, s. 1999](https://csc.gov.ph/phocadownload/userupload/irmo/mc/1999/mc14s1999.pdf) | Section 1 (p.1), section 27 Tables I-IV (pp.3-6), section 33 (p.7) | Ordinary eligibility confirmation, monthly/daily/30-day LWOP table earnings, hour/minute conversion and confirmed ordinary non-working-day exclusion. No payroll calculation or leave approval is inferred. |
| [CSC Resolution 2600838](https://csc.gov.ph/phocadownload/userupload/irmo/policy%20resolutions/2026/CSC%20Resolution%20No.%202600838%20-%20Amendment%20to%20the%20Policies%20on%20Flexible%20Work%20Arrangements%20in%20Governtment%20CSC%20Resolution%20No.%202200209.pdf) | Amended V.B.2.2-2.6 (pp.3-6); retroactive effectivity paragraph (p.6) | Approved four-day shape; holiday/day-off distinction; conservative declaration-timing handling; ten-hour VL/SL charge and eight-hour reversion. Operative-fact exceptions require HR confirmation. |
| [CSC explanation, 16 July 2026](https://csc.gov.ph/csc-grants-agencies-more-flexibility-in-updated-four-day-workweek-setup) | Four-day schedule, holidays and non-retroactive adjustment explanation | Corroborating guidance; the resolution is the operative calculation source. |

Resolution 2600838 amends Resolution 2200209 (circulated by MC 6, s. 2022).
It specifies retroactive effect from **2026-03-06**, used by `CscWorkRules`.
The existing `CSC_VL_SL_1999_V1` registry supports dates from **1999-08-23**;
that retained software cutoff is not a verified reconstruction of all historical
effectivity/publication periods. Earlier or specially governed cases require HR
review and another policy version. Unknown policy versions fail validation.

`PolicyReference` carries source URL, policy/version, supported-from date and rule
identifier. Deduction rows link Tables IV, sections 1/33, or V.B.2.3/2.4/2.5/2.6 as
applicable. The range reference no longer claims full section 30 implementation:
compensatory service, approved core hours and actual forty-hour service are not
modeled. Accrual rows identify the chosen section 27 table; unchanged CWW monthly
earnings are consistent with V.B.2.6, without inferring qualifying service.

### Tables and decimal precision

`CscPolicy1999` preserves literal printed entries using `BigDecimal` exclusively.
No leave-credit calculation uses `double` or `float`. Credit scale is exactly three
places; unsupported precision fails instead of silently rounding.

| Table | Independent fixture/coverage |
| --- | --- |
| I | All 12 monthly rows, both VL and SL; 1 qualifying month = 1.250 each, 12 = 15.000 each. |
| II | All 30 daily rows; 1 = 0.042, 2 = 0.083, 12 = 0.500, 24 = 1.000, 30 = 1.250. Zero is an explicit software boundary. |
| III | All 61 printed half-day present/LWOP rows, totaling a verified 30-day basis. Preserve 4.5 present = 0.187 and 16.5 = 0.687. No quarter-day interpolation. |
| IV | All 60 minute rows and eight hour rows. Preserve 30 minutes = 0.062; whole hours plus remainder-minute lookup makes 90 minutes = 0.187. |

Minute conversion happens once per date and is summed across dates. A fraction is
of that date's effective working duration and must produce whole minutes (half a
600-minute day = 300 minutes = 0.625 credits). The ten-hour full-day extension is
1.250 under V.B.2.6, not a claim that Table IV prints a ten-hour row.

### Compressed workweek

For an approved four-by-ten-hour weekday schedule and confirmed ordinary VL/SL
context, a full working-day absence costs 1.250. A holiday on a scheduled day costs
zero; the other compressed workdays remain ten hours. A weekend holiday does not
automatically trigger weekday reversion.

Eight-hour reversion is calculated only when an event falls on the designated
Monday-Friday day off, was announced **before Monday**, and the same schedule is
resolved across the entire Monday-Friday week. A day then costs 1.000. The
before-Monday gate is a conservative sufficient-input restriction of this software,
not an additional CSC deadline. Same-day/late/unknown declarations, missing weekly
assignment facts or schedule changes produce incomplete results and no projected
balance. Already-rendered work and intraday declaration timing are not represented;
the system does not retroactively guess under V.B.2.5.

### Read-only accrual and balance previews

HR explicitly supplies eligibility, verified service reference and one basis:
qualifying full months matching complete month boundaries; verified daily service
in a single month; or applicable Table III present/LWOP quantities. No schedule is
treated as attendance. Missing evidence/eligibility produces warnings and unknown
earnings; missing/contradictory quantities fail with an explanatory validation error.
Future service, missing/unconfirmed schedules, missing opening accounts, overlap
with an opening or an existing accrual in the period prevent balance projection.

Deduction previews support active credit-based VL/SL, partial dates and current
ledger balances as of the business date. Positive, zero and negative projections
are retained exactly. Negative results warn; no amount is capped, no switch to
another leave type occurs, and no LWOP record/account/transaction is created.
Missing inputs/openings or ranges before the opening prevent projection.

Both preview paths execute read-only repeatable-read transactions. Tests take
ledger transaction counts and complete ordered row snapshots, account metadata,
balances and audit counts around repeated previews. They prove identical results,
unchanged ledger rows/balances, no deduction/accrual entry and no alternate account
creation. MVC tests also exercise CSRF, validation and successful form submissions.
Previews are advisory snapshots, not reservations or a promise of a later balance.

### Security, audit and PostgreSQL

HR and System Admin maintain schedules, assignments and calendar; **only HR** can
view/call either balance preview. Normal employees and approving roles are denied
by explicit Spring Security routes and method authorization, including direct
service calls. Persisted actor state/roles/credential version are rechecked under
account locks for configuration writes. POSTs require CSRF; forms bind allowlists.

Configuration changes use the existing foundation master-data model (authorized
session, persisted actor checks, versions, transactional audit); they do not add a
new password prompt. Existing password confirmation for account access/password
operations remains intact and is covered by the preserved tests. Whether LGU policy
requires additional confirmation for schedule/calendar changes is left for HR.

Successful writes include before/after audit snapshots in the same transaction.
Validation, conflicts and audit failures roll back rather than creating successful
audit entries for failed writes. Preview calls do not create business audit rows.
Database history triggers prohibit deletes/truncates. Direct SQL constraints protect
structural integrity; direct privileged SQL is not an application audit API.

* **V8**: schedule/day/assignment UUID primary keys, foreign keys, unique schedule
  code and schedule/weekday, checked durations/dates/kinds, active effective-date
  index and schedule-reference index; serialized overlap guard; definition freeze
  and no-delete/truncate triggers. No PostgreSQL extension is required.
* **V9**: official calendar UUID/FKs, checked types/scopes/required references,
  partial active scope/date uniqueness, range index and history triggers.
* **V10**: additive inactive-schedule insertion/extension/reactivation guard with
  schedule-row locking. V1-V9 checksums, particularly V7, are unchanged.

## NOT YET IMPLEMENTED

No automatic accrual scheduler or accrual-posting endpoint. No employee leave
application, draft/submission, approvals, HR finalization, signatures, Form 6 PDF,
notifications, attendance, payroll or real employee import was added. Existing
ledger transaction types are a foundation, not proof of these workflows.

## Rules Requiring HR Confirmation

* Eligibility and authoritative qualifying-service facts, including appointment,
  assumption/separation, interrupted service, special laws and part-time/teacher
  regimes. A checkbox records supplied context; it does not determine legal status.
* Table III applicability when VL is exhausted and reconciliation of actual records
  to its 30-day basis (including February/31-day months).
* Approved local CWW adoption, exceptions, pre-promulgation good-faith practices,
  historical policy periods and publication/effectivity evidence.
* Intraday/late work suspensions, work already rendered, essential 24/7 skeleton
  staffing, overnight holiday allocation and changing schedules during holiday weeks.
* Section 30 core hours/compensatory service, section 32 partial suspensions, section
  56 exhausted-credit conversion/LWOP, special leave and payroll rules. These are
  not implemented by the ordinary VL/SL preview.
* HR/System Admin shared configuration authority, need for password confirmation,
  cancellation/correction procedures and audit retention.

## Known limitations and verification

Only one partial date can be entered through the current form; the service accepts
multiple dates. Calendar coverage is explicitly verified by HR; absence of a row
does not prove an official day is working. Configuration correction changes future
previews. Full-day events cannot express partial-day suspension. The resolver
queries per date and is bounded to 366 days; bulk optimization is future work.

Use Java 21 and `./mvnw.cmd -Pintegration verify`. `test`/`package` without that profile
do not run PostgreSQL ITs. Tests use Docker/Testcontainers or explicit
`TEST_DATABASE_URL`, `TEST_DATABASE_USERNAME`, `TEST_DATABASE_PASSWORD`, with a
separate generated schema per class. Do not point test configuration at production.

Resume focused verification: **181 unit cases + 54 PostgreSQL cases passed**, zero
failures/errors/skips. Final full `-Pintegration verify` run: **392 tests passed**
(227 unit/MVC + 165 PostgreSQL), **0 failures, 0 errors, 0 skipped**, **BUILD SUCCESS**.
All **157** pre-milestone cases are preserved; this entire milestone adds **235**
(3 clock + 178 policy + 54 work/calendar/preview integration cases). This resume
adds seven cases to the 228 already added in the starting commit, and strengthens
existing assertions. Correcting the independent Table III CSV is a source-based
expectation correction, not removal or weakening of the test.

The Spring Boot plugin repackaged `target/hrmis-0.0.1-SNAPSHOT.jar` as the executable
artifact. Reports are `target/surefire-reports`, `target/failsafe-reports`, and the
complete final log is `target/full-verify.log`. The first failing focused log was
superseded by the successful corrected focused run (`target/focused-integration.log`);
its diagnosed failures are recorded in Repository findings above.

This workstation uses installed Java 21.0.2 and Maven 3.9.6, and an isolated
PostgreSQL 17.11 instance on loopback via the external-test-database option.
Docker startup is not exercised. No production migration/deployment is performed.
The bundled Maven executable was used after the PowerShell wrapper downloader hit
a TLS error; the repository POM/dependencies and integration profile were unchanged.
Launching the packaged JAR as a separate HTTP server was not part of verification.

Generated binaries, downloaded CSC PDFs/rendered pages, Maven caches, temporary
database files/password and logs live under ignored `.tools`, `.m2` and `target`.
No credentials or real employee data are included in the intended change.

Recommended next milestone: **Employee Leave Application + CSC Form 6 data capture
+ Draft/Submission + Status Tracking**, initially stopping at
`PENDING_DEPARTMENT_HEAD`. Do not extend into approvals/finalization yet.

## Reverification after workspace relocation — 2026-09-14

The repository is now at `C:\hrmosystem`, at commit `c80d2ab`. The former
OneDrive workspace path is absent. A fresh offline Maven `-Pintegration verify`
run using the repository's Java 21 and isolated PostgreSQL 17 test instance
passed **392 tests (227 unit/MVC + 165 PostgreSQL)** with **zero failures,
errors or skips**, and rebuilt the executable `target/hrmis-0.0.1-SNAPSHOT.jar`.
The current complete log is `.tools/calculation-build.log`; XML results are in
`target/surefire-reports` and `target/failsafe-reports`. Older logs named above
were not retained in the relocated copy. No application code, tests or migrations
were changed during this reverification. Production deployment and a separate
packaged-JAR HTTP smoke test remain outside this verification.
