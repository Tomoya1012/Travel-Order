# PostgreSQL backup and replacement restore

The entire dedicated database is backed up, including ledger, workflow histories,
audit, signature BYTEA, supporting-file BYTEA, immutable reviews/manifests,
prospective snapshots and stored Form 6 PDF bytes/hashes. No separate file store
exists. PostgreSQL roles, passwords, host configuration, TLS and application secrets
are not database-dump contents; preserve/reprovision those separately and securely.

## Backup

Use matching PostgreSQL 17 client tools, a protected PGPASSFILE and the environment
table in [deployment](PRODUCTION_DEPLOYMENT.md). Use the release role for this
initial maintenance procedure. Stop application writes and take the backup before
resuming. This deliberate maintenance window permits exact before/after fingerprints.
It is not an online PITR solution.

Pre-create a protected destination **outside the database failure domain**: an
independent host/storage service with controlled, encrypted access. A different
directory on the same disk is not sufficient. Host selection must supply encryption,
key custody, off-host copy verification and scheduling; the script cannot infer them.

```powershell
./ops/Backup.ps1 -PgBin <postgres-bin> -Destination <protected-destination> -RetentionDays <approved-days> -WritesStopped
```

The script runs integrity checks, then `pg_dump --format=custom` to a `.partial`
file, validates the archive listing and renames it only on success. UTC timestamp
plus UUID prevents collisions. A JSON manifest records archive/check-file SHA-256,
source database, creation time and retention. Exit failure is nonzero; no password
is passed on the command line. Never interpret a lone partial/check file as success.

Retention prunes only this tool's completed timestamped sets, after a successful
backup, retaining at least the newest two even when old. RetentionDays is required,
not an invented HR retention policy. Backup lifecycle, legal holds and medical-data
retention need approval; document the difference between backup expiry and source
record retention. The archive is not encrypted by pg_dump. Protect it and its
manifest/checks, encrypt transport/storage, and keep encryption keys separately.

Monitor completed-manifest age, archive checksum verification, copy success,
destination free space and failed process exits. Schedule and alerting remain
host-specific. No PITR/WAL archive is implemented: **RPO is the last successful
off-host backup; every later transaction may be lost**. Choose frequency/RPO/RTO
before cutover. Retention and frequency are separate settings.

## Replacement restore

1. Stop writes and preserve the failed database for reconciliation. Never overwrite
   or clean it. Pick the matching JAR/schema generation and verified backup manifest.
2. An administrator creates a new empty replacement database owned by an admin
   identity. Provision the release/runtime identities if restoring to a new cluster;
   recover their secrets separately. Revoke PUBLIC privileges on the replacement DB
   and CREATE on public schema. Grant CONNECT to both roles and **temporary CREATE
   on the replacement database to release only** so the archive can create `hrmis`.
   Do not pre-create the archive's `hrmis` schema or application tables.
3. Point PGDATABASE at the replacement and PGUSER at release. Invoke:

   ```powershell
   ./ops/Restore.ps1 -PgBin <postgres-bin> -Manifest <backup.json> -ReplacementDatabase <new-database>
   ```

4. The script refuses the original database name or a nonempty target, verifies both
   checksums, runs `pg_restore --no-owner --no-acl --exit-on-error --single-transaction`,
   then reruns checks. Counts, ledger totals and sorted all-table fingerprints must
   match the stopped source. Fingerprints cover every row, including file/signature
   bytes, without printing them. Hash/ledger/finalization checks also fail explicitly.
   Large databases will need a measured scalable verification plan; this current
   all-table fingerprint method consumes memory/time proportional to database size.
5. Revoke temporary database CREATE, run `runtime-grants.sql` as release, and verify
   the runtime privilege boundary. Do not transfer ownership to runtime. Restoring
   without ACLs is intentional: grants are re-established from the reviewed template.
6. Start the matching JAR as runtime against replacement, require readiness UP and
   private access checks, compare representative record counts/evidence hashes,
   retrieve an existing Form 6, restart and repeat read-only checks.
7. Reconcile every post-backup transaction before switching traffic/admitting writes.
   Obtain operational approval. A passing restore is not permission to lose later work.

No `--clean`, Flyway clean or destructive in-place restore is used. Do not retry
into a partially changed target; investigate and provision another empty replacement.
Local rehearsal uses disposable databases and fictional fixtures only; off-host
recovery/encryption/RTO must be rehearsed on the selected staging platform.

## Installed local UAT evidence — 21 September 2026

With primary application writes stopped, the installed PostgreSQL 17.11 tools
created a nonempty custom archive plus SHA-256 manifest and integrity checks under
`C:\HRMIS\backup`. Restore into `hrmis_uat_restore_20260921015136` passed all-table
and byte-evidence fingerprint comparison. Runtime grants were reapplied and
temporary database CREATE revoked. The installed JAR reached readiness against
the replacement on loopback 8081, then stopped; the primary resumed and its stored
PDF/exactly-one deduction checks passed again. The replacement database is retained
as fictional rehearsal evidence. `backup/restore-evidence.json` identifies the set.

This local same-PC destination and seven-day rehearsal setting are acceptable only
for UAT; they do not protect against PC/disk loss or establish production retention.
No off-PC backup destination or scheduled backup job has been configured. Before
production, approve retention/recovery objectives, encrypted off-host storage and
an independently tested restore. The operator-only
`ops/windows/Test-InstalledUatRestore.ps1` is for the dedicated fictional installation
in temporary-process mode, before Windows service installation. Do not rerun it
against services; use the controlled service stop/start procedure and the general
backup/restore scripts for subsequent rehearsals.

References: PostgreSQL 17 [pg_dump](https://www.postgresql.org/docs/17/app-pgdump.html)
and [pg_restore](https://www.postgresql.org/docs/17/app-pgrestore.html).
