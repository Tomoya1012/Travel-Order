# Oracle Cloud handoff — prepare only, no cloud deployment performed

**ORACLE FREEZE:** no migration/provisioning, production DNS/TLS or go-live until
the user explicitly confirms supervisor approval through the
[supervisor gate](UAT_SUPERVISOR_SIGNOFF.md). Human UAT remains pending.

Local Windows UAT is described in [LOCAL_UAT_DEPLOYMENT.md](LOCAL_UAT_DEPLOYMENT.md).
Cloud availability, VM OS/architecture, capacity, DNS and public TLS have not been
provisioned or verified. Always Free eligibility/capacity is an external requirement,
not an availability guarantee. Human UAT and operational approval precede deployment.

## Release and topology

- Source checkpoint `be574a92df4f54f7a187c1600ef2ecd62b03059c`; deployment tooling
  is additional uncommitted work. Approve and record its final commit before release.
- Tested installed JAR SHA-256:
  `69922677900DB40EDB129A474F6177C4D6081BFFB3CC0A705BBB9B627DA3B4E0`.
- Java 21 and PostgreSQL 17; install supported host/architecture builds, matching
  PostgreSQL client tools and the host's approved PowerShell 7 if using these scripts.
  Do not copy Windows binaries or the UAT CA/private configuration to Linux.
- Target: Internet → `hrmis.andapangasinan.com` → HTTPS proxy →
  `127.0.0.1:8080` Java → loopback PostgreSQL. This handoff assumes one host;
  remote DB/proxy topology needs separately reviewed TLS, firewall and trust settings.

## Provisioning sequence for the future approved host

1. Create an unprivileged `hrmis` service identity and protected directories:
   `/opt/hrmis/app`, `/etc/hrmis`, `/var/log/hrmis`; operators own code/config,
   service can read runtime config and write only its logs/temporary files.
   Install the hash-verified JAR at `/opt/hrmis/app/hrmis.jar`.
2. DBA creates an empty dedicated database owned by a DBA, then runs
   [provision.sql](../ops/database/provision.sql) there. Set independent passwords
   through protected provisioning, never shell arguments or committed SQL.
   Use SCRAM and loopback-only PostgreSQL/HBA rules for the required identities.
3. Supply protected `/etc/hrmis/release.properties` with `DB_URL`,
   `HRMIS_DB_SCHEMA=hrmis`, `MIGRATION_DB_USERNAME`, `MIGRATION_DB_PASSWORD`.
   A release operator, not the application service, runs:

   ```sh
   java -jar /opt/hrmis/app/hrmis.jar --spring.profiles.active=prod-release --spring.config.additional-location=file:/etc/hrmis/release.properties
   ```

   Require successful V1–V19 migration and validation. Then run
   [runtime-grants.sql](../ops/database/runtime-grants.sql) as the release role.
4. Supply `/etc/hrmis/runtime.properties` with `DB_URL`, `DB_USERNAME`,
   `DB_PASSWORD`, `HRMIS_DB_SCHEMA=hrmis`, `spring.datasource.hikari.schema=hrmis`,
   `spring.jpa.properties.hibernate.default_schema=hrmis` and
   `logging.file.name=/var/log/hrmis/application.log`. Configure bounded log rotation.
   Runtime must have no release/bootstrap/recovery secrets. Keep release config
   unreadable by `hrmis`; give runtime config read-only access to that identity.
5. Review/install [Linux service template](../ops/linux/hrmis.service.example) as
   `/etc/systemd/system/hrmis.service`. Confirm `/usr/bin/java`, PostgreSQL's actual
   service unit and log-directory permissions for the chosen distribution. The
   template is not Linux-host-tested. After review: `systemctl daemon-reload`,
   `systemctl enable --now hrmis`; inspect status and protected logs.
6. Render [nginx template](../ops/proxy/nginx.conf.example), replacing every
   `REPLACE_*` token. Obtain a valid public certificate through the approved CA
   procedure and test renewal. Preserve fixed forwarded headers and loopback bind.
   Validate nginx configuration before reload. OCI rules and host firewall admit
   HTTPS only (plus port 80 if required for approved redirect/CA validation); SSH
   only from approved administrator sources; no public 5432/8080/debug ports.
7. DNS owner creates the approved `hrmis.andapangasinan.com` record pointing to
   the assigned public address. If DNS is managed at Wix, modify only that subdomain
   record. Preserve `www.andapangasinan.com`, the public Wix site and other records.
   Do not publish an AAAA record without working IPv6 routing/firewall/TLS.
8. Require `/actuator/health/liveness` and `/actuator/health/readiness` to return
   status-only `UP`; run [SMOKE_TEST.md](SMOKE_TEST.md), privilege probes and
   off-host restore rehearsal on the selected staging host before public acceptance.

## Backup, restoration and rollback

Use the host-specific PostgreSQL bin directory, protected `PGPASSFILE` and external
`PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`. Stop app writes before backup/fingerprint
capture. These example paths must be provisioned and access-controlled first:

```powershell
& /opt/hrmis/ops/Backup.ps1 -PgBin /usr/lib/postgresql/17/bin -Destination /mnt/hrmis-backup -RetentionDays 30 -WritesStopped
# DBA creates a distinct empty replacement and temporary release CREATE privilege.
# Set PGDATABASE to that replacement before restore; select the exact verified manifest.
& /opt/hrmis/ops/Restore.ps1 -PgBin /usr/lib/postgresql/17/bin -Manifest /mnt/hrmis-backup/REPLACE_MANIFEST.json -ReplacementDatabase hrmis_restore
```

Thirty days is an example, not an approved records-retention policy. Replace it
with the approved policy. Backup storage must be encrypted and outside the VM/DB
failure domain with separately controlled access; demonstrate retrieval after VM
loss. Reapply runtime grants, revoke temporary CREATE, start the matching JAR on
replacement, verify fingerprints/private document retrieval and reconcile later
transactions before switching. Keep writes stopped on failed validation. Retain
the previous JAR/config and follow [ROLLBACK.md](ROLLBACK.md); never downgrade
schema blindly or restore over a live database. Schedule and alert on backups only
after restore testing and agreed recovery objectives.

## Clean-data transition and acceptance gates

Never promote the UAT database/accounts/transactions, generated signatures, local CA
or UAT credentials. Start production with clean V19 and separately approved import
of real master data, accounts/routes, work calendars, opening balances, verified
agency/officer identities and HR-approved supporting-document policies. Reconcile
imports with HR before enabling submissions. Preserve imported provenance without
inventing historical signatures or names.

Still required: human UAT sign-off, approved VM and operational owner, stable address,
DNS/TLS owner, patch/monitoring plan, off-host backup and restore/RPO/RTO evidence,
privacy/security review, real-data/import approval, HR policy/configuration approval
and recovery/account-support arrangements. Local UAT success does not meet these
production gates. No cloud account, DNS or Wix configuration was changed here.
