# Rollback and forward-fix decision

1. If integrity is uncertain, stop application writes immediately and preserve logs,
   current database and deployment/configuration identifiers. Avoid repeated retries.
2. Application-only rollback is allowed only after confirming the earlier JAR is
   compatible with the **current** schema and data. A prior green build alone is
   not compatibility evidence. Never start an older JAR blindly after migrations.
3. Prefer a verified forward fix after production writes exist. Keep migration
   history immutable and use reviewed additive changes; never Flyway clean, edit
   applied migrations, disable integrity triggers or grant runtime ownership.
4. If restore is required, use [replacement restore](BACKUP_RESTORE.md), preserving
   the current DB. A restore loses changes after the backup unless reconciled.
   Identify ledger entries, workflow/signatures, supporting evidence, audit and
   PDF records written since backup; obtain an approved reconciliation decision.
5. Start only the matching compatible artifact against replacement, verify role
   grants/readiness/evidence hashes and smoke checks, then obtain authorization to
   switch routing and resume writes. Record the decision and displaced artifacts.

Rollback ownership, downtime tolerance, RPO/RTO, transaction reconciliation and
traffic-switch mechanism must be confirmed for the chosen host before cutover.
This document does not authorize deleting or overwriting a production database.
