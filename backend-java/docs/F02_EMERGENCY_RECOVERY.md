# Emergency recovery and login-abuse protection

Starting checkpoint: `413606d`; baseline 713 tests. No new schema or seeded
credential is required. V1–V18 are unchanged.

## Restricted recovery command

Normal assisted recovery remains the preferred path. If all normal recovery
officers are locked, an authorized host operator can restore one **existing,
enabled HR or System Admin account**. The command cannot create accounts, assign
roles, enable disabled accounts, or waive the required password change. If no
enabled recovery-officer account exists, this command refuses recovery; account
provisioning/access decisions require a separate authorized procedure.

There is no emergency HTTP endpoint. The recovery implementation is not a bean
in the normal application. Only the explicit `emergency-recovery` profile starts
its runner, and that runner requires both explicit enablement and a non-web
application context. An authenticated application caller is rejected even if it
attempts to call the recovery implementation directly.

An operator must hold an independent, cryptographically random 32-byte credential,
encoded as 64 hexadecimal characters in a protected file outside the repository.
Its SHA-256 digest is configured separately; hashing operates on the decoded
32 bytes. Generate/store this material with the organization's secret-management
process. Do not use a user password, example value, repository file, or command-line
argument as emergency material. The file and all supplied settings must be
accessible only to authorized operators/the maintenance process.

Required protected environment settings:

| Variable | Value |
|---|---|
| `HRMIS_EMERGENCY_ENABLED` | Exactly `true`, only for this invocation |
| `HRMIS_EMERGENCY_SECRET_FILE` | Protected file containing the 64 hex characters |
| `HRMIS_EMERGENCY_SECRET_SHA256` | 64-character SHA-256 hex digest of decoded material |
| `HRMIS_EMERGENCY_ACCOUNT_ID` | Exact existing account UUID, verified out of band |
| `HRMIS_EMERGENCY_CREDENTIALS_VERSION` | Current credential version from an authorized read of that account |
| `HRMIS_EMERGENCY_TEMPORARY_PASSWORD` | New temporary password meeting existing rules; supplied through protected environment storage |
| `HRMIS_EMERGENCY_REFERENCE` | Operator identity/incident approval reference, 1–200 characters; never a secret |

Procedure:

1. Verify the incident, intended officer, account UUID and credential version
   under the LGU's operator authorization process. Stop the normal single-node
   application for this maintenance operation. Do not use the first-admin
   bootstrap profile: it is for an empty user table only.
2. Supply the protected environment above and the existing database settings.
   Launch the executable JAR with only non-secret arguments:

   ```text
   java -jar target/hrmis-0.0.1-SNAPSHOT.jar --spring.profiles.active=emergency-recovery --spring.main.web-application-type=none
   ```

3. On success the command closes its application context. Password replacement,
   lockout reset, credential-version increment, forced-change flag and the
   `EMERGENCY_ACCOUNT_RECOVERED` audit entry commit atomically. Audit failure
   rolls the operation back. The audit identifies the account, reference, old/new
   credential versions and non-web operator channel, with a null application-user
   actor; it never contains material, hashes or passwords.
4. Rotate the emergency credential and digest after use, revoke the old material,
   remove emergency/temporary-password environment settings, and restart normally.
   The old invocation cannot replay against the incremented credential version.
   Material is rotatable, not automatically erased by the application; possession
   remains a privileged operator capability until revoked.
5. Privately deliver the temporary password to the verified officer. At next login
   the officer must choose a different password before using recovery or business
   screens. Existing sessions fail credential-version checks on their next request.
   The officer can then use normal assisted recovery for other accounts.

Missing/invalid configuration, bad material, stale version, non-officer, disabled
or absent target, or an authenticated caller fails closed. Invalid material is
checked before account lookup. There is no public username lookup/reset facility.

## Login throttling

The normal web security chain throttles POST `/login` before password verification:

- At most 10 admitted attempts per case-sensitive username/socket-peer pair in a
  fixed one-minute window; at most 120 per socket peer across usernames.
- Source is `getRemoteAddr()`. Client `Forwarded` and `X-Forwarded-For` headers are
  ignored. Proxy deployment must later provide a separately reviewed trusted-source
  contract; no proxy configuration is introduced here.
- At most 10,000 active source/pair windows are retained. Identity keys are bounded
  hashes, not retained raw usernames. Capacity exhaustion rejects new windows until
  existing windows expire; flooding cannot evict active abuse counters.
- Rejections use the same `/login?error` response for existing and absent accounts.
  They do not reach authentication or generate account-specific lockout events.
  No source window is a permanent ban. Shared-source contention is bounded by the
  one-minute expiry.
- Successful login clears only its username/source pair, not the source budget
  or another account's counters. Committed assisted reset/password change clears
  only the target username's pairs; rolled-back writes do not clear them.
- Password-confirmation checks, bcrypt hashing, database lockout threshold and
  lockout audits retain their existing behavior. Throttling does not unlock accounts.

Counters are process-local and disappear on restart; database account lockouts and
credential versions persist. Restart therefore does not restore locked accounts.
This is a single-node design. Shared distributed rate limits become necessary if
multi-instance hosting is introduced; that deployment work is outside this batch.

Tests exercise all-officers-locked recovery, roles, forced change, stale sessions,
invalid material/configuration, replay, audit rollback, the command's protected-file
path, assisted-reset counter clearing, bounded windows, restart semantics, forwarded
headers, generic rejection responses and unchanged lockout auditing.
