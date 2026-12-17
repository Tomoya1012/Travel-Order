# Supervisor / HR approval gate

**Status: NOT READY FOR SIGN-OFF. No supervisor approval received.**
Public hostname DNS/TLS passed on the host; second-PC acceptance and human role UAT are pending.
Do not interpret unchecked boxes, technical smoke or silence as approval.

## System and build

- System: **HRMIS Leave Management System**
- Environment: **LGU LAN UAT — fictional records only**
- Final human-friendly URL: **https://uat-hrmis.andapangasinan.com/** (active).
- Current technical URL: `https://192.168.1.5/` (internal CA).
- Git commit: `be574a92df4f54f7a187c1600ef2ecd62b03059c`.
- JAR SHA-256: `69922677900DB40EDB129A474F6177C4D6081BFFB3CC0A705BBB9B627DA3B4E0`.
- Flyway: **V19**. Uncommitted deployment/documentation changes must receive a
  final traceable commit/reference before signed acceptance is archived.

## Evidence to review

| Gate | Result |
|---|---|
| Technical fictional workflow / security / immutable document smoke | Passed; current read-only retest passed |
| Browser-only access with no certificate warning on second PC | Failed report: "site cannot be reached"; UAT-001 under diagnosis |
| Second-PC 443 reachable, 5432/8080 unreachable | Pending; host boundaries verified |
| Employee / Head / Mayor / Vice Mayor / HR / Admin human coverage | All pending; see HUMAN_UAT.md |
| Reported issue summary | 1 open High access issue (UAT-001); no reported Blocker/Medium/Low; human role testing pending |
| Open Medium/Low issues | None reported; not acceptance evidence |
| All Blocker/High fixed and human-retested | Cannot conclude before human UAT |
| Backup / replacement restore / restored readiness | Passed on installed fictional UAT; same-PC backup only |
| Stable address / certificate renewal ownership | Reservation pending; certificate installed; user owns manual DNS-01 renewal |

V20 supports abroad VL, SL with configured evidence, both commutation values and
all-paid/all-unpaid certification. No partial pay split is offered. Other leave
codes, 30+ calendar-day intake, Mayor-own-leave and unimplemented reassignment
remain outside the configured employee workflow. Existing overlap and signed
evidence continuity guards remain. Review the [current option inventory](LEAVE_OPTION_COMPLETENESS.md).
Mandatory supporting-document rules still require HR approval; no thresholds invented.

## Decision — completed only by the authorized supervisor

- [ ] APPROVED FOR ORACLE CLOUD PRODUCTION MIGRATION
- [ ] APPROVED WITH CONDITIONS
- [ ] NOT APPROVED — RETURN TO UAT

Supervisor name: ____________________

Position/title: ____________________

Date: ____________________

Signature/acknowledgment per LGU process: ____________________

Remarks/conditions and responsible owners: ____________________

Maintain completed personal/signature evidence in the LGU's approved records
system; this repository contains the blank template and non-sensitive status only.
Conditional approval must state whether migration is authorized and which conditions
must be satisfied first. User must explicitly confirm supervisor approval before
the Oracle phase begins.

## Oracle freeze

Until that explicit confirmation: no production VM provisioning, official database
migration, `hrmis.andapangasinan.com` changes, final production TLS, copying UAT
transactions into production or declaration of go-live. Oracle material is prepared
only. Eventual migration uses a clean approved production dataset, never UAT leave
transactions. Supervisor approval is not itself a claim that production go-live
checks have passed.
