# Single UAT issue log

Human role testing remains deferred. The second-PC browser check reported a
connection failure; its root cause is unconfirmed and is not yet attributed to
application code. Supervisor approval remains blocked pending resolution/retest.

Current reported UAT issues (including deployment/access): Blocker **0**, High **1**, Medium **0**, Low
**0**. Update these counts whenever a row is added or its severity changes.

| ID | Date/time + zone | Tester role | UAT application ID | Screen/action | Reproduction steps | Expected | Actual | Severity | Reproducible yes/no | Fixed yes/no | Retest result |
|---|---|---|---|---|---|---|---|---|---|---|---|
| UAT-001 | Logged 2026-09-21 15:27 +08:00; exact tester attempt time pending | Second-PC tester; role unspecified | N/A, before login | Open UAT hostname | Open normal browser on second PC; enter https://uat-hrmis.andapangasinan.com/ | Warning-free login page without setup | User reports "site cannot be reached"; exact error/network details requested | HIGH, access; provisional pending diagnosis | Pending repeat; not reproduced on host | No | Pending second-PC diagnosis and repeat |

### UAT-001 diagnostic evidence

All three services remain Running. Host remains `192.168.1.5/24`, Public profile.
Router DNS (`192.168.1.1`), Cloudflare and Google return `192.168.1.5`; normal
host HTTPS login returns 200 with public certificate validation. Caddy listens on
the LAN IP:443; Java/PostgreSQL remain loopback. Approved Caddy-only Public TCP443
allow rule is enabled for `192.168.1.0/24`. No matching explicit inbound block was
found in the inspected active firewall rules; this does not prove packet delivery
from the second PC or rule out third-party/network filtering. Browser error code,
actual tester network/VPN state and repeat result are outstanding. The user later
confirmed browser code `ERR_ADDRESS_UNREACHABLE`; this indicates a reachability
failure, not a demonstrated certificate-validation error. Requested a browser-only
comparison with `https://192.168.1.5/` (stop at any certificate warning) and ICT
confirmation of client IPv4/network/VPN state. No workaround or root cause is assumed. No firewall,
router, DNS, browser or certificate settings changed during diagnosis.

Further user evidence: direct browser access to `https://192.168.1.5/` also fails;
tester reports IPv4 `192.168.1.85`. The server has an on-link `192.168.1.0/24`
route through Wi-Fi. A narrowly targeted reachability probe returned a timeout
and a local `Destination host unreachable`; neighbor discovery for `.85` had no
resolved hardware address (`00-00-00-00-00-00`). The active Caddy allow rule reports
`Enforced`. This supports a local network/neighbor-discovery problem before HTTPS,
not a demonstrated TLS/application defect. Client isolation, guest/VLAN separation,
an offline client or other link-layer filtering remain possibilities, not confirmed
causes. ICT must verify the awake client's address/mask/gateway and actual network,
then inspect access-point isolation without broadly disabling security. No router,
firewall or tester configuration changes have been made. The user subsequently
confirmed the tester is awake and on the same LAN with mask/gateway matching;
access-point isolation status remains unknown. ICT network inspection is the next
required step; do not expand the application firewall or bypass TLS as a workaround.

Use IDs `UAT-001`, `UAT-002`, etc. Include only fictional record references and
necessary details. Never record passwords, tokens, signature images/bytes, real
medical contents or unnecessary PII. Keep acknowledgment signatures and real staff
identities in the approved LGU records process, not public source control.

## Triage rules

- **BLOCKER:** data loss, unauthorized access, wrong/duplicate deduction, corrupted
  evidence/signature, supported workflow cannot complete, failed backup/restore,
  repeated application crashes.
- **HIGH:** other supported-workflow obstruction, wrong routing/Form 6 data,
  unusable document review, important security failure. If it meets a Blocker
  definition, use the higher severity.
- **MEDIUM:** confusing but usable behavior or minor validation issues.
- **LOW:** cosmetic/text/layout issues.

No Blocker/High may remain unresolved or without a successful retest before
supervisor approval. Medium/Low need explicit disposition and accepted conditions.

## Blocker/High correction procedure

Reproduce with fictional data; record root cause; make the smallest safe correction;
add a focused regression test and run affected tests. For material changes to core
security/workflow/ledger logic, run the full existing suite plus new tests with
zero failures/errors/unexplained skips. Rebuild the executable JAR; record commit,
SHA-256 and tests in [UAT_RELEASE_LOG.md](UAT_RELEASE_LOG.md). Stop writes, preserve
rollback evidence, install the approved JAR in `C:\HRMIS`, restart services and
rerun technical checks. The human tester must repeat the exact failing scenario.
Record their retest result before closing the issue. No unrelated features.
