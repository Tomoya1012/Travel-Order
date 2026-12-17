# Human acceptance testing — fictional local UAT

The tester URL is **https://uat-hrmis.andapangasinan.com/**; public-trust HTTPS is
active and verified on the host. Follow [browser-only access status](UAT_ACCESS.md).
Second-PC browser acceptance remains pending; normal testers need no manual CA setup.
This is not official leave
processing. Use separate assigned accounts/browser profiles; obtain credentials
privately from the UAT operator. Never upload real medical files or signatures.
Use new fictional applications; preserve the technical smoke's finalized record.

| Tester | Required checks |
|---|---|
| Employee | Change the issued temporary password; log out/in; create ordinary VL and SL drafts; edit dates/details; preview; attach a fictional allowed file; sign/submit; verify read-only submitted evidence/status/history; retrieve finalized Form 6 and print preview; verify another employee's record is inaccessible. |
| Department Head | See only routed pending applications; inspect details and applicant evidence; recommend using a fresh fictional signature; verify the decision/history and absence from pending work; test rejection on a separate application. |
| Mayor / Vice Mayor | Test each approved route with separate fictional records and correctly assigned accounts; inspect recommendation; approve/reject with fresh fictional evidence; verify wrong-route access is denied. Technical smoke covered Mayor; human acceptance must also cover the configured Vice Mayor route. |
| HR certifier | Review each supporting document; confirm pending/unaccepted evidence prevents certification as applicable; verify both balances, charge, dates, agency/officer names; certify/finalize once; repeat click must not create a second deduction; retrieve identical immutable Form 6. |
| HR/Admin | Configure fictional master data, routes, work schedule, approved balances and agency/officer identities; verify readiness and pending-issues reports; provision accounts and test assisted recovery; confirm unsupported scenarios remain blocked. |

## Normal tester setup: browser only

ICT completes DNS, TLS and network checks first. The tester only opens an approved
browser, types the released UAT URL and logs in with privately issued credentials.
No PowerShell, certificate import, hosts-file edit, software installation or
firewall/proxy change is a tester step. Do not bypass certificate warnings; report
them to ICT and stop. Use approved LGU staff in their actual roles with fictional
test records and fictional evidence only.

## Execution record — do not pre-mark passes

User confirmed a second PC is available; role testing will occur later. The
following human cases are **NOT RUN** until a tester reports results. Capture
date/time, browser, fictional application ID and issue references in the results.

| Case | Role | Scenario | Result / date / evidence or issue ID |
|---|---|---|---|
| B01 | Ordinary tester | Open final URL in Edge/Chrome/Firefox; warning-free login page; log in with no setup actions | FAIL reported 2026-09-21: site cannot be reached; UAT-001; browser details/retest pending |
| E01 | Employee | Login, issued-password change, logout and re-login | NOT RUN |
| E02 | Employee | Draft/edit/preview ordinary VL and supported retrospective SL; upload fictional evidence when configured | NOT RUN |
| E03 | Employee | Fresh fictional signature and password; submit; verify status/history | NOT RUN |
| E04 | Employee | Head returns for correction; edit, review evidence revision, freshly sign and resubmit | NOT RUN |
| E05 | Employee | Finalized Form 6 download/repeated retrieval/print; unrelated record denied | NOT RUN |
| D01 | Department Head | Routed inbox/detail; recommend approval with fresh signature/password | NOT RUN |
| D02 | Department Head | Recommend disapproval on separate fixture; verify recommendation history | NOT RUN |
| D03 | Department Head | Return for correction, then inspect the employee's resubmission | NOT RUN |
| A01 | Mayor | Routed inbox; approve/disapprove separate applications with signature/password | NOT RUN |
| A02 | Vice Mayor | Independently exercise configured route and approve/disapprove with signature/password | NOT RUN |
| A03 | Each authority | Unrelated application unavailable; wrong route/role denied | NOT RUN |
| H01 | HR certifier | Supporting-document review; pending/rejected evidence blocks where applicable | NOT RUN |
| H02 | HR certifier | Both balances and certification facts; stale/insufficient-credit blockers on separate fixtures | NOT RUN |
| H03 | HR certifier | Finalize once; repeated action cannot double-deduct; retrieve correct immutable Form 6 | NOT RUN |
| M01 | HR/Admin | Employee/account maintenance, authority configuration, schedules/calendar and opening balances | NOT RUN |
| M02 | HR/Admin | Assisted recovery and forced password change; pending-issues report | NOT RUN |

ICT separately records second-PC TCP 443 reachable, 5432 and 8080 unreachable;
those technical port tests are not assigned to ordinary testers. A browser pass
does not substitute for role acceptance. Preserve the automated finalized fixture;
create separate fictional records for negative paths without direct DB edits.

Check date presentation against Asia/Manila and examine Form 6 print layout on
the LGU's intended printer. Confirm historical names/balances do not change when
current configuration changes; never rewrite old evidence to fill unavailable data.
Document categories remain configurable with **no invented mandatory thresholds**:
HR has not yet approved rules. Record policy decisions separately from defects.

## Report each issue in the single log

Use [UAT_ISSUES.md](UAT_ISSUES.md), including severity, reproducibility, fix state
and human retest result. Track installed builds in [UAT_RELEASE_LOG.md](UAT_RELEASE_LOG.md).

- Role and browser/version
- Date/time including timezone
- Fictional application ID
- Steps and expected result
- Actual result and severity
- Redacted screenshot only if useful

Never include passwords, tokens, signature-image contents, medical-document
contents or private employee details. Security, wrong balances/deductions, data
loss, blocked supported workflows or failed recovery stop acceptance. Cosmetic
issues may be logged for later with HR agreement.

## Acceptance record

The UAT coordinator records tester/date/result for each row, the installed JAR
hash, second-PC certificate/network result, backup/restore evidence, unresolved
defects and explicit HR sign-off. Automated technical smoke does not substitute
for HR policy approval or this human acceptance. Production must start with an
approved clean dataset; do not promote fictional UAT accounts or transactions.
Complete [UAT_SUPERVISOR_SIGNOFF.md](UAT_SUPERVISOR_SIGNOFF.md) only after actual
coverage and issue dispositions. No open Blocker/High is permitted. Oracle stays
frozen until the user explicitly confirms the authorized supervisor's approval.
