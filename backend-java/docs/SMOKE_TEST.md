# Deployed smoke checks

`ops/Smoke.ps1 -HttpsBase <https-origin> -HttpBase <http-origin>` performs read-only
external checks: certificate validation (no bypass), HTTP redirect to the canonical
HTTPS host, login response, HSTS/CSP/frame headers, session cookie flags, status-only
liveness/readiness, and unauthenticated access restrictions. It does not log in,
upload or create production transactions. Run from outside the server network too.
No real host/domain exists yet, so live TLS/proxy execution remains next-session work.

## Staging-only authenticated checklist

Use approved fictional accounts/data in an isolated staging database. Keep test
passwords out of console transcripts, screenshots and committed files. Never run a
transactional smoke test against live production without a separately approved
live-test and reconciliation procedure.

- Verify HTTP redirects, certificate chain/hostname/expiry, TLS protocols, CSP,
  HSTS and secure cookies; check the backend/DB ports cannot be reached publicly.
- Send forged Forwarded/X-Forwarded-* headers externally. Confirm the proxy replaces
  them, redirects keep the canonical host and throttling receives the true peer IP.
- Log in/out; verify forced password change, old-session rejection, unauthorized
  employee/HR/Admin access and safe error responses. Exercise bounded login throttle
  using fictional accounts without locking real recovery officers.
- Open employee page, Department Head inbox, approving-authority inbox and HR inbox
  under the respective accounts; confirm cross-role access remains denied.
- Confirm DB/schema release history and readiness; simulate DB unavailability in
  staging to confirm readiness fails without revealing connection details.
- Complete one supported sanitized VL/SL workflow. If requirements are configured,
  upload a fictional file, verify owner/routed-HR access, pending/rejected blocking,
  and immutable accepted review. Do not enable unsupported leave scenarios.
- Verify exactly one certification/deduction; repeated finalization cannot deduct
  again. Generate/download/retrieve Form 6 twice and compare SHA-256/bytes.
- Restart the app; expect re-login and persistence of evidence, ledger/documents,
  forced-change/lockout state. Repeat existing-document retrieval and readiness.
- Rehearse backup and replacement restore, then repeat read-only evidence/health
  checks. Rehearse restricted emergency recovery in staging with disposable material.
- Inspect application/proxy/PostgreSQL logs for passwords, tokens, request/medical
  content or binary bytes; verify rotation, disk alerts and backup-age alerts.

Record exact commit, JAR checksum, host/config versions, operators, timestamps,
test outcomes and unresolved issues in protected operational records. No cutover
until the release, restore and smoke gates pass and ownership is assigned.
# Installed local UAT evidence

On 21 September 2026 the installed JAR passed the full fictional HTTPS workflow
through Caddy, plus process-restart persistence, immutable PDF retrieval, runtime
DDL denial and installed backup/replacement restore/startup. The operator helper
is `ops/windows/LocalUatSmoke.java`; its repeat mode is `--read-only`. Never rerun
fixture creation after its completed state exists. See
[local deployment](LOCAL_UAT_DEPLOYMENT.md) for commands and service/second-PC
acceptance, and [human UAT](HUMAN_UAT.md) for manual role checks.
