# Employee leave option inventory

Baseline: committed and pushed V20 `d7f021134b4ba2f4fbe45a623bbd34baee2ebecd`,
853 passing tests. Baseline JAR SHA-256:
`4D17030D522FCF57D0F1BCE3F41DB61EE41CA68E5B2E890F6BEFF7F755171A49`.
V20 was deployed in place on Daphne on 23 September 2026. Its V19 backup,
previous JAR and unchanged historical fingerprints are retained under
`C:\HRMIS\releases\v20-20260923T001548Z`. Read-only HTTPS/authentication/logout and
historical Form 6 retrieval passed. This document tracks subsequent development;
it does not identify an uncommitted build as deployed.

## Inventory and configuration

| Option actually present | Employee availability | Submission, review, approval, HR, Form 6 |
|---|---|---|
| VL / within Philippines | Active credit-based VL, verified account and intake setup | Existing V20 workflow; location required |
| VL / abroad | Same VL configuration | Existing V20 workflow; location bound to signed revision and Form 6 |
| SL / in hospital | Active credit-based SL, verified account and intake setup | Existing V20 workflow; illness and configured private documents |
| SL / out patient | Same SL configuration | Existing V20 workflow; illness and configured private documents |
| Commutation Requested / Not Requested | Both choices for all offered VL/SL details | Signed fact and Form 6 data; no invented payment workflow |
| Whole / half scheduled day | Both, within offered dates | Certified charge; full-paid or full-unpaid outcome, never partial pay split |
| MEDICAL_CERTIFICATE / AFFIDAVIT | Private upload categories | Upload, signed manifest, immutable HR acceptance, Form 6 evidence |
| TRAVEL_AUTHORITY / OTHER_REQUIRED_SUPPORT | Existing private upload categories | Same document framework; no automatic legal requirement inferred |
| Other administrator-created leave codes | Hidden from employee intake | Reference data only; no eligibility/credit/workflow policy inferred |
| 30+ calendar-day requests | Excluded from date selection and rejected before saving through HTTP | Accountability-clearance workflow remains unimplemented; do not describe it as complete |
| Mayor's own employee application | New/edit/sign action hidden; history remains accessible | Superior-authority policy/workflow remains unimplemented; self-approval prohibited |

Only VL and SL are seeded by migrations. There is no hidden enum of additional
employee leave types. Administrator `active` and `creditBased` flags are reused;
activating another reference code does not falsely advertise a working workflow.
HR/Admin can inspect `/leave-operations/intake` before applicants fill a form.
It identifies missing office Head, executive, HR certifier, account/role readiness,
salary, opening accounts, schedule and verified intake period. Existing authority
screens retain scoped/global resolution, including an explicitly configured Vice
Mayor where that existing ordinary-employee route applies. Head-own-leave uses
the configured Mayor and omits self-recommendation.

Both VL/SL are enabled by default in reference data; actual employee availability
requires their existing verified configuration. A zero balance remains eligible.
Required document categories continue to use the approved deployment properties
`hrmis.supporting.required-vl` / `hrmis.supporting.required-sl`; no new duration or
diagnosis requirement is invented. The form displays these requirements before
signing. Configuration changes after submission remain subject to the existing
continuity/security guards; availability is not permission to bypass a later
revocation, changed calculation, conflicting absence or rejected evidence.

## Scope and preservation

No schema change is needed: no V21, and V1–V20 remain unchanged. Form 6 layout,
historical document storage, signatures, immutable manifests, pay derivation and
deduction guards remain unchanged. Old migration SQL and historical verification
documents may describe former restrictions; they are not current employee options.
Authentication recovery and evidence-retention messages are not unimplemented
leave paths and retain their security purpose.

## Verification

Focused visible-option matrix and one final regression run are pending. The matrix
iterates all four detail kinds, both commutation values and paid/unpaid outcomes,
including half days, configured medical/affidavit evidence, review/finalization,
Form 6 data and stored-byte reuse. Additional checks cover hidden missing routes,
Mayor intake, reference-only types, early date validation and administrator access.

Deployment of this change still requires a committed/pushed checkpoint under the
user's deployment instruction. No automatic commit or Oracle deployment is authorized.
