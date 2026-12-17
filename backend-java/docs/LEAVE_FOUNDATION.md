# Leave configuration and credit foundation

This document records the earlier 157-test milestone. The completed follow-on
business clock, schedules/calendar and read-only CSC previews are documented in
[Work time and CSC calculation foundation](WORK_TIME_CSC_FOUNDATION.md), including
the final 392-test verification and V8-V10 migrations. V7 remains unchanged.

This milestone extends the existing Spring MVC / Thymeleaf / JPA modular
monolith. It reuses session authentication, password confirmation, ordered
account locks, bean validation, Flyway, and transactional `AuditService` writes.
No private spreadsheet or real employee data is imported.

## Access and screens

| Operation | Role | Routes |
| --- | --- | --- |
| Enable/disable accounts; edit assigned roles | SYSTEM_ADMIN | GET/POST `/accounts/{id}/edit` |
| Configure signing assignments; view history | SYSTEM_ADMIN | `/admin/signing-authorities`, GET/POST `/new`, GET/POST `/{id}/edit` |
| Configure leave types | SYSTEM_ADMIN | `/admin/leave-types`, GET/POST `/new`, GET/POST `/{id}/edit` |
| View credit accounts and ledger | HR | GET `/leave-credits`, GET `/leave-credits/{id}` |
| Verify an opening | HR | GET/POST `/leave-credits/opening` |
| Post manual credit/debit adjustment | HR | POST `/leave-credits/{id}/adjustments` |

These are session-authenticated HTML endpoints, not a public REST API. POST
requests require CSRF tokens. Controllers bind allowlisted DTO fields. Entities,
password hashes and existing passwords are never exposed to these screens.
Invalid inputs return 400, conflicting changes return 409, missing records 404,
and authenticated unauthorized requests 403. Unauthenticated requests go to login.

The previously approved employee-record access and password recovery policies
remain intact: HR and System Admin maintain employees including salary, and both
can reset every account. Credit maintenance is HR-only, as specified by the
README's separation of duties. A user with both roles can perform both sets of
operations. System Admin has no implicit signing authority.

Account access changes require the operator's current password. The transaction
locks and rechecks persisted actor privileges, checks the submitted credential
version, records each status/role change and advances the session credential
version. Disabled then re-enabled accounts cannot reuse old sessions. Disabling
does not erase a password or clear a lockout. Password reset remains the separate
recovery mechanism. An administrator cannot disable themselves or remove their
own SYSTEM_ADMIN role through this form; another administrator must do it.

## Signing assignments

`SigningAuthorityService.save` administers the existing entity.
`resolve(AuthorityType, UUID departmentId, LocalDate asOf)` returns a safe
`Optional<AuthorityView>` to HR/System Admin callers.

* Effective dates include both endpoints. Null end date means open-ended.
* Department Head always requires a department and never falls back to LGU-wide.
* HR certifier, Mayor and Vice Mayor may be scoped or LGU-wide. A dated scoped
  assignment takes precedence over an LGU-wide assignment. Different departments
  may have concurrent assignments; the same type and exact scope may not overlap.
* Resolution checks assignment active/date/scope and the assignee's current
  enabled/unlocked account and matching role. An ineligible scoped assignment
  fails closed; it does not silently fall back to a different official.
* Keep `active` checked when end-dating an assignment. Past and future assignments
  remain listed. Deactivation withdraws an assignment from resolution for all
  dates. Date resolution is not a replay of historical account/role status;
  assignment history remains separately queryable even after role revocation.
* Prospective assignments require an eligible account and active department.
  Historical corrections/end dates remain possible after an assignee loses a role.
* Updates use a version check, and before/after audit data includes person,
  scope, dates and active state. There is no delete endpoint; SQL deletion and
  truncation are rejected.

PostgreSQL serializes overlap checks through a persisted guard row. This protects
direct SQL writers as well as the application and causes stale repeatable-read
writers to fail rather than accept an ambiguous assignment. An upgrade with
existing overlapping assignments fails for operator correction; it does not
silently change assignments. The migration needs no PostgreSQL extensions.

## Leave types, verified openings and ledger

VL and SL are seeded as safe configuration, with no employee balances. Other
types can be created, renamed and deactivated. Codes use uppercase letters,
digits and underscores, beginning with a letter. A type that has verified
accounts retains its code and credit basis so prior records keep their meaning.

HR initializes each employee/type exactly once from a verified source record.
For example, fictional Employee X can have SL `30.000` and VL `15.250` as of
`2026-06-30`. The service stores the opening amount/date, authenticated verifier,
verification timestamp, source and reference, and an `OPENING_BALANCE` entry in
one audited transaction. It does not fabricate earlier accruals. Zero openings
are allowed. Initialization requires an active employee and active credit-based
type. No bulk spreadsheet import is provided in this milestone.

Amounts use Java `BigDecimal` and PostgreSQL `NUMERIC(14,3)`; excessive precision
is rejected by the application, never silently rounded. Transactions store a
nonnegative magnitude; DEDUCTION and ADJUSTMENT_DEBIT subtract it. Non-opening
amounts must be positive. Current balance is the signed ledger sum through today;
`LeaveCreditService.balance(accountId, asOf)` supports historical totals.
There is no mutable current-balance column or balance cache.

The ledger supports OPENING_BALANCE, ACCRUAL, DEDUCTION, ADJUSTMENT_CREDIT and
ADJUSTMENT_DEBIT. Only verified opening and manual adjustment posting are exposed
by this milestone's services/screens. ACCRUAL and DEDUCTION are storage foundations
for later validated business workflows, not an accrual calculator or an
administrative shortcut around future HR finalization.

Manual adjustments require a reason and unique reference. Their source is
`MANUAL_ADJUSTMENT`. Corrections can link `compensates_id` to an earlier entry on
the same account, with the opposite direction. Partial compensations are allowed;
this is not a full-reversal-only operation. Existing entries and opening metadata
cannot be updated, deleted or truncated through ordinary SQL. Corrections append
new entries and audit events. No negative-balance entitlement rule is invented:
an explicitly entered debit may produce a negative ledger total. Dates entered
through the opening/adjustment screens must be on or before today and cannot
predate the account's verified opening.

The unique `(leave_account_id, source, reference)` key reserves a namespace for
future application deductions, for example source `LEAVE_APPLICATION` and a
stable application reference. Account locks serialize posts. Identical opening
or adjustment retries return the original record; the same reference with a
changed payload conflicts. Retries retain the original verifier/creator and
timestamp. Future posting services must preserve these locking and exact-payload
checks and add application-state/idempotency checks at HR finalization.

## Schema and files

V1–V6 are unchanged. `V7__leave_configuration_and_ledger.sql` adds:

* `signing_authorities.version`, overlap guard/trigger and history protections.
* `leave_types`, including safe VL/SL configuration and optimistic versioning.
* `leave_accounts`, unique employee/type, immutable verified opening metadata.
* `leave_transactions`, immutable entries, reference uniqueness, one opening per
  account, amount/type/date/correction checks and foreign keys/indexes.
* A deferred constraint requiring every verified account to commit with its
  matching opening transaction. Opening metadata and its transaction cannot drift.

| Changed or added files (under `src/main` unless stated) | Purpose |
| --- | --- |
| `java/gov/lgu/hrmis/identity/dto/AccountEditForm.java` | Access-edit DTO |
| `identity/entity/UserAccount.java`, `identity/service/AccountManagementService.java`, `AccountWriter.java`, `AccountAccess.java`, `identity/controller/AccountController.java` under the Java package root | Account access changes, password confirmation, audit and navigation permissions |
| `identity/entity/SigningAuthority.java`, `identity/repository/SigningAuthorityRepository.java` | Versioned assignments and locking |
| `identity/authority/AuthorityForm.java`, `AuthorityView.java`, `SigningAuthorityService.java`, `SigningAuthorityController.java` | Signing administration and resolver |
| `security/FoundationActor.java`, `SecurityConfiguration.java` | Persisted actor rechecks and explicit route authorization |
| `leave/type/LeaveType.java`, `LeaveTypeRepository.java`, `LeaveTypeForm.java`, `LeaveTypeView.java`, `LeaveTypeService.java`, `LeaveTypeController.java` | Leave configuration |
| `leave/account/LeaveAccount.java`, `LeaveAccountRepository.java`, `OpeningBalanceForm.java`, `LeaveAccountView.java`, `LeaveCreditService.java`, `LeaveCreditController.java` | Verified accounts, balance/ledger queries, opening and adjustment operations |
| `leave/transaction/TransactionType.java`, `LeaveTransaction.java`, `LeaveTransactionRepository.java`, `TransactionView.java`, `AdjustmentForm.java` | Immutable ledger model and safe DTOs |
| `leave/FoundationValidationException.java`, `FoundationControllerAdvice.java` | Safe domain/conflict responses |
| `resources/templates/accounts/edit.html`, `accounts/list.html`, `fragments/layout.html` | Account editing and navigation |
| `resources/templates/authorities/form.html`, `authorities/list.html` | Signing administration |
| `resources/templates/leave/types.html`, `type-form.html`, `accounts.html`, `opening.html`, `ledger.html`; `foundation-error.html` | Configuration and credit screens |
| `resources/db/migration/V7__leave_configuration_and_ledger.sql` | Schema/constraints/seed configuration |
| `src/test/java/gov/lgu/hrmis/persistence/LeaveFoundationIT.java` | New PostgreSQL, service, concurrency, permissions and MVC tests |
| `docs/LEAVE_FOUNDATION.md`, `docs/ACCOUNTS.md` | Milestone and account handoff |

## Verification and remaining scope

Run `./mvnw.cmd -Pintegration verify` with Docker/Testcontainers or the existing
`TEST_DATABASE_URL`, `TEST_DATABASE_USERNAME`, `TEST_DATABASE_PASSWORD` setup.
Tests use isolated schemas and fictional records. Existing tests are preserved.

Final verification on 2026-09-11: **157 tests passed**, with zero failures, errors
or skips (46 unit/MVC + 111 PostgreSQL integration tests). All original 112 tests
passed unchanged; `LeaveFoundationIT` adds 45 cases covering role permissions,
account access/confirmation/stale updates, authority dates/scope/overlaps/history,
opening uniqueness and verification, decimal validation, signed balances,
compensating entries, SQL immutability, audit rollback, concurrent/idempotent
writes, and browser form creation/editing/posting. The executable JAR built
successfully using Java 21.0.12.1 and PostgreSQL 17.11. The external local test
database option was used; Docker startup and a separate packaged-JAR HTTP smoke
run were not exercised for this milestone. Reports are in
`target/surefire-reports` and `target/failsafe-reports`.

This earlier milestone did not implement CSC accrual/working-day calculations;
their read-only foundation is now covered by the follow-on document above.
Leave applications, approvals, signatures, notifications, attachments and Form 6
PDF remain subsequent Phase 1 work. HR should confirm adjustment/reference
procedures and scoped-over-global routing during UAT. Production migration and
real balance verification/import have not been performed.
