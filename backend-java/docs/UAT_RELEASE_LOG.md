# UAT release traceability

## UAT-R001 — currently installed, unchanged

- Application Git commit: `be574a92df4f54f7a187c1600ef2ecd62b03059c`.
- JAR SHA-256: `69922677900DB40EDB129A474F6177C4D6081BFFB3CC0A705BBB9B627DA3B4E0`.
- Flyway: V19; migrations V1–V19 unchanged.
- Installation preparation time: `2026-09-21T01:32:54.8931305Z` from deployment
  manifest. Services were installed/repaired later that day; this is not a claimed
  exact service activation timestamp. Protected installation logs retain that evidence.
- Deployment scripts/docs contain uncommitted changes; they are not represented
  by the application commit. Record their final approved commit when committed.
- Application issue IDs fixed: none. Prior deployment corrections: PostgreSQL
  daemon wait, working directory and WinSW LocalService configuration; technical
  restart checks passed. These were not human-reported application bugs.
- Tests: prior complete milestone 804 passed; deployment package reran 24
  production-configuration tests, zero failures/errors/skips, BUILD SUCCESS.
- Technical retest in the current phase: CA-validated HTTPS, cookie/header checks,
  status-only health, V19, persisted exactly-one deduction and identical stored PDF
  passed. Services/role identities, JAR hash and host firewall/listeners confirmed.
- Human retest: **pending**; second PC available, role testing deferred by user.
- No application rebuild, redeployment or new migration in this phase.

## UAT infrastructure preparation — same JAR

On 21 September 2026, user chose public DNS-01 UAT TLS, authorized the scoped A
record for owner publication and accepted manual renewal ownership. A UAT-only
Let's Encrypt order is pending exact TXT publication approval; no new certificate
or proxy configuration deployed. Posh-ACME state-directory fallback was corrected
and the existing order successfully reopened from protected installation state.
Preparation/completion scripts pass PowerShell syntax checks; completion is not
executed until the DNS prerequisite is met. No application regression suite was
rerun for these operator/documentation changes. Human retest remains pending.

## UAT infrastructure activation — 21 September 2026

The user confirmed publication of both scoped Wix records. Exact A/TXT values
were verified through Cloudflare `1.1.1.1`, Google `8.8.8.8` and both authoritative
Wix nameservers. The existing Let's Encrypt order completed for
`uat-hrmis.andapangasinan.com` only. Certificate validity is
`2026-09-21T06:18:58Z` to `2026-12-20T06:18:57Z`; manual renewal owner is the user.

Validated configuration/certificate installed at `2026-09-21T07:19:40.4189618Z`.
The administrator then restarted only the proxy (PID changed from 13288 to 10068);
app PID 10332 and PostgreSQL PID 7100 remained unchanged. Exact restart time is in
protected service logs. Installed certificate status records the rollback config.

Normal DNS and Windows public CA trust passed HTTPS login, readiness/liveness,
secure session cookie/header and anonymous protected-route redirect checks with
no bypass or custom root. Existing IP HTTPS evidence smoke also passed: same PDF,
exactly one deduction, V19. Second-PC/human acceptance remains pending. No DNS
records were changed by the assistant; no application, JAR, schema or firewall
changes. JAR remains UAT-R001. Stage-script syntax and `git diff --check` passed.

## Subsequent release template

| Field | Required value |
|---|---|
| Release ID | |
| Application Git commit / working-tree status | |
| Deployment tooling commit | |
| JAR filename / SHA-256 | |
| Flyway version | |
| Actual deployment timestamp + timezone | |
| Issue IDs fixed / root causes | |
| Tests run / counts / failures / errors / skips | |
| Backup / rollback reference | |
| Technical smoke result | |
| Exact human scenario / retester role / result / date | |

Configuration-only TLS changes must also be recorded, even if the JAR hash is
unchanged. Never put secrets, private keys or test-account passwords in this log.
