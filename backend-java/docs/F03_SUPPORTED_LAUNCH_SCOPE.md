# Supported launch scope and pending-issue review

Historical F03 checkpoint. V20 superseded its abroad, commutation, sick-leave and
all-unpaid restrictions. Use [the current option inventory](LEAVE_OPTION_COMPLETENESS.md)
for employee availability; the record below describes the earlier verification.

This is a product capability matrix, not new CSC/legal policy. Existing calculator,
eligibility, readiness and signing-authority rules continue to apply. Unsupported
draft facts may be saved for HR discussion, but cannot acquire an applicant signing
challenge or be submitted. Server checks apply independently of browser controls.

| Class | Combination/factor | Current behavior |
|---|---|---|
| A — supported end to end | Ordinary domestic VL, commutation not requested, fully paid approval, no other approval particulars | Can submit, recommend, approve and finalize when all C conditions hold |
| A — supported end to end | Ordinary retrospective SL, inpatient/outpatient, within the existing five-calendar-day gate, commutation not requested, fully paid approval | Same, with required illness details and all C conditions |
| A/C | Supported full-day or 0.500 partial-day calculation, standard/flexible or supported verified compressed schedule | Existing calculation and F01 overlap rules apply; same-date partial requests cannot be combined |
| B — unavailable process | Abroad VL | Block before applicant signing: travel-authority supporting-document review is unavailable |
| B — unavailable process | Future/today SL, SL beyond existing five-day gate, leave of 30+ calendar days | Existing medical/supporting-document or accountability-clearance gates remain; no uploads added |
| B | Non-VL/SL or inactive/non-credit-based type | Existing server-side type rejection remains |
| C — evidence/configuration required | Verified eligibility/calendar readiness, supported schedule, salary, required details, verified opening account, sufficient credits | Block until the existing required facts/configuration are available; never convert to unpaid automatically |
| C | Eligible own-department Head and unambiguous downstream authority/HR routes | Existing routing rules and stage-specific eligibility remain authoritative |
| D — policy/process required | Requested commutation | Preserve in draft; block applicant signing until policy and the required process are implemented |
| D | Unpaid approval allocation or nonblank other approval particulars | Block before approval challenge and recheck at commit, including pre-existing challenges |
| D | Partial approval, self-routing, reassignment, cancellation, reapproval | No new transition or policy is invented |
| D | Post-signing calendar/schedule changes altering calculation facts | Surface the discrepancy and block finalization; no silent replacement of signed facts |

The matrix is factorized: a request must satisfy every applicable row. Draft
validation and existing calculation/readiness gates remain stricter where needed.
Milestone 1 now adds [private supporting-document intake](SUPPORTING_DOCUMENTS.md)
for otherwise-supported ordinary VL/SL only. Uploading evidence does not enable
any class B/D scenario or change these eligibility gates. The original F03
"no uploads added" statement describes that earlier checkpoint.
Disapproval still requires its signed reason and creates the existing terminal
state; it does not become an unsupported-case recovery shortcut.

`SupportedLaunchScope` centralizes deterministic applicant/approval capability
checks. Applicant review shows the reason before a signature is offered. Approval
screens explain the fully paid/no-other-particulars restriction. Forged POSTs
cannot bypass either gate. HR finalization retains its prior unsupported-case
checks for legacy records as defense in depth.

## Authority and calculation continuity

`/leave-operations/issues` is a read-only report for persisted, current HR/System
Admin operators, linked from navigation. It lists all pending application references,
states and detected issues even when an invalid route removes an item from its
normal signing inbox. Other roles and mutation requests are denied.

- Department Head routes retain documented frozen-assignment semantics. Later
  Head-assignment edits alone do not invalidate a frozen route. The routed account
  must still be usable and retain the Head role.
- Approving/HR routes retain their existing assignment identity, version, active
  dates, authority type and account-role checks. Changed/expired assignments,
  locked/disabled officers, required password changes and missing roles are surfaced.
- The report does not reassign, cancel, alter evidence, approve or finalize anything.
  HR/Admin must distinguish a correctable account/configuration problem from a case
  requiring an approved route-continuity policy.
- HR's final review compares the current per-date calculation (schedule identities,
  versions, minutes, classifications, policy and charges) with the signed submission
  calculation. Canonical comparison normalizes JSON keys/numbers. Changes block even
  when the total working days stay the same. Current balances are still checked
  separately and may legitimately change; they are not frozen by this comparison.
- Both operator roles see calculation-fact discrepancies. HR also sees finalization
  readiness/credit blockers. The report explicitly states that no detected issue
  is not permission to sign; existing signing services remain authoritative.

No historical application, revision, challenge, signature, decision or ledger row
is rewritten. Existing supported histories are preserved. Tests for formerly
accepted commutation/mixed-paid approvals/changed final charges now assert the
requested launch restriction; isolated rollback-only legacy fixtures retain
coverage of HR's final defense. V1–V18 remain unchanged and no migration is added.

## Decisions still required from HR

- Which implemented evidence/process permits abroad VL, commutation and other
  supporting-document-dependent requests?
- Whether/how to support unpaid or partial allocations and other approval particulars.
- What authorized reassignment/cancellation/reapproval process applies after an
  officer or schedule/calendar becomes incompatible with an already signed record.
- Whether/how compatible same-date partial leave may be proved without overlap.

Until those decisions are approved and implemented, the relevant paths fail closed.
