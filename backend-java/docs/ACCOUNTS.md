# Account provisioning and assisted recovery

System Admin can create user accounts at `/accounts/new`, optionally link them
to an active employee without an existing account, and assign one or more
system roles. New accounts are enabled and require a password change at first
sign-in. Assigning an approval-related role does not create a signing authority.

Both **HR and System Admin can reset any account**, including accounts with
privileged roles. This is the project owner's confirmed policy. Other roles
cannot browse accounts or reset another user's password. Account creation is
restricted to System Admin. Both support roles can use `/accounts` and
`/accounts/{id}/reset`.

## Recovery workflow

1. A user who forgot their password or is locked out contacts HR or System Admin.
   The sign-in page displays this instruction. There is no email reset link or
   public self-service password-reset endpoint.
2. The support officer verifies the user's identity through the LGU's approved
   process and opens the account's reset form.
3. The officer enters a replacement temporary password twice, records a recovery
   reference, confirms identity verification, and enters their own current
   password to authorize the action.
4. The system replaces the stored password hash, clears failed-login lockout,
   increments the account's credential version, requires a password change,
   and appends an audit event in the same database transaction.
5. The officer shares the temporary password privately with the verified user.
   The application does not send it to email, chat, or another service.
6. The user signs in with that temporary password and is directed to
   `/account/password`. They must choose a different password before accessing
   any business screen or action.
7. Saving the new password invalidates the current session as well as any other
   sessions using the prior credential version. The user signs in again with
   their chosen password.

Existing passwords are never displayed. Account views contain neither passwords
nor hashes. Passwords are stored using the existing Spring Security delegating
encoder with bcrypt, not plaintext or reversible encryption. Form password
inputs are always rendered empty, including after errors. Audit records contain
account IDs, action/state metadata and the recovery reference, never submitted
passwords or stored password hashes. Support officers know only the temporary
password they set; the subsequent password is chosen by the user.

Replacement passwords must have at least 8 characters and at most 72 UTF-8
bytes, and the confirmation must match. Passwords are not trimmed. A replacement
must differ from the current password. Any signed-in user can also visit
`/account/password` to change their own password by confirming the current one.

## Authorization, lockout and concurrency

Routes and service methods enforce the role policy. Provisioning and reset
require the operator's password on every action. Failed confirmations use the
same configured lockout threshold as login. Their audit entries and failed
attempt counters commit in a separate transaction, so a failed operation does
not erase lockout progress. Successful confirmation does not change the
account's last-login timestamp.

Mutation transactions lock the actor and target account rows in UUID order,
recheck the actor's enabled/locked state, credential version and current roles,
then perform the write. Reset forms include the target credential version;
stale forms return 409 instead of replacing a password changed in the meantime.
Audit failure rolls back the password, lockout and credential-version changes.
User/role creation and their audit entries also share one transaction. Database
uniqueness rejects concurrent attempts to duplicate usernames, email addresses,
or employee links.

Every authenticated request rechecks the current credential version. A reset or
password change invalidates older sessions on their next request, across
application instances. Already-running requests are not retroactively cancelled.
Temporary-password sessions can access only the password-change flow, local
styles, and logout; they cannot perform account or personnel operations. CSRF
protection remains enabled throughout. A support officer resetting their own
account is signed out immediately.

A password reset **does not enable a disabled account**. Disabled accounts stay
disabled. System Admin can now enable/disable accounts and edit existing roles
through the access-edit screen described in [Leave Foundation](LEAVE_FOUNDATION.md).
Emergency recovery when every support officer is locked out now uses the restricted
[non-web operator command](F02_EMERGENCY_RECOVERY.md), which also documents bounded
login throttling. MFA remains future work. No account or role assignment is automatically
created for development or normal startup. The existing opt-in first-admin
bootstrap still works and never overwrites existing accounts.

## Files and migration

| Files | Purpose |
| --- | --- |
| `identity/controller/AccountController.java`, `PasswordController.java` | Thin controllers, allowlisted form fields, blank password inputs and logout after password changes |
| `identity/dto/` | Create/reset/change forms and password-free account views |
| `identity/service/` | Account directory, provisioning/reset, password rules and transactional writes |
| `identity/entity/UserAccount.java`, `identity/repository/UserAccountRepository.java` | Password replacement, lockout reset and ordered account locking |
| `security/AccountPrincipal.java`, `AccountAuthenticationService.java`, `SessionAccountService.java`, `SessionAccountFilter.java`, `SecurityConfiguration.java` | Credential-version sessions, password confirmation, forced change and route policy |
| `templates/accounts/`, `templates/login.html`, `templates/home.html`, `templates/fragments/layout.html` | Account screens and recovery guidance |
| `db/migration/V6__account_password_recovery.sql` | Credential version and required-password-change columns |
| `src/test/java/gov/lgu/hrmis/persistence/AccountRecoveryIT.java`, `identity/PasswordRulesTest.java` | Real database recovery/provisioning, role matrix, password rules and rollback checks |

V1-V5 migrations are unchanged. V6 gives existing accounts credential version 0
and does not force existing users to change passwords. Newly provisioned and
reset accounts require a change. No passwords or accounts are seeded by V6.

## Running and verification

Use the [existing build, database and bootstrap setup](ORGANIZATION.md).
Run `./mvnw.cmd verify` for unit/MVC tests and packaging, and
`./mvnw.cmd -Pintegration verify` for all PostgreSQL integration tests. The latter
uses Docker or the explicitly configured `TEST_DATABASE_*` variables. Tests use
only fictional data in isolated schemas.

On 2026-09-11, Java 21.0.12.1 / PostgreSQL 17.11 `-Pintegration verify`
passed all **112 tests**: 46 unit/MVC tests and 66 PostgreSQL integration tests,
including 24 account-recovery cases. There were no failures, errors or skips.
The 12 actor/target combinations cover both support roles resetting all six
account roles. The executable JAR was built successfully. This used the
external test database option; Docker startup was not exercised. Reports are
in `target/surefire-reports` and `target/failsafe-reports`.

A separate packaged-JAR HTTP check passed administrator bootstrap, account
provisioning, required first-password changes, HR-assisted recovery, password
non-disclosure, previous-session invalidation, and forced password replacement
after recovery. It also checked login/logout and existing organization forms.
The temporary application and database were stopped, and the isolated smoke
schema was removed. No application-database accounts were created.

The subsequent [leave foundation milestone](LEAVE_FOUNDATION.md) adds System
Admin account enable/disable and role editing, signing-authority management,
leave types, verified opening balances and credit adjustments. Its verification
section is the current test-status reference. Applications and approvals remain
future work.
