# Finalized CSC Form No. 6 document

Resumed from WIP commit `9f58529`. The preceding verified core-workflow checkpoint
is `ba64e4d`, with 617 passing tests. This milestone preserves the existing
`FINALIZED` workflow and deduction behavior; it adds no workflow stage.

## Layout and historical data

The layout source is [CSC Form No. 6, Revised 2020, Annex A to CSC MC No. 05,
s. 2021](https://www.csc.gov.ph/downloads/category/298-mc-no-05-s-2021-amendment-to-omnibus-rules-on-leave-csc-mc-no-41-s-1998-as-amended?download=2331:cs-form-no-6-revised-2020-application-for-leave-secured),
also referenced in the earlier application and approving-authority handoffs.
The existing PDFBox renderer reproduces its numbered sections on 8.5 × 13-inch
pages, followed by a paginated evidence appendix. Print at actual size and retain
the appendix. This is a generated historical copy, not a PKI-signed PDF.

Document values come from the preserved submission revision, applicant signature,
Department Head recommendation/signature, Mayor/Vice Mayor decision/signature,
HR certification/signature and routing snapshots. Current employee, department,
position, authority, schedule, calendar and ledger values do not replace those
historical facts. Current accounts are read to authorize access.

The form distinguishes submitted working days, approving-authority paid/unpaid
days and the HR-certified credit charge. Compressed schedules can make those
quantities differ. Section 7.A uses the preserved HR balance before/after the
deduction. Its "Total Earned" entry means the certified available balance,
including verified opening and ledger adjustments; the system does not reconstruct
a lifetime accrual total. The appendix states this interpretation explicitly.

All four signature images are verified against their stored SHA-256 hashes and
600 × 200 dimensions before rendering. The appendix records evidence identifiers,
signature hashes/times, certification and ledger references, routing snapshots,
renderer version and generation time. Long values are retained in the appendix
when they cannot fit legibly in a front-page field.

## Immutable storage and repeated generation

V16 (`V16__finalized_form6_documents.sql`) creates `leave_form6_documents` and its
integrity triggers. V1–V15 remain unchanged. Each finalized application has at most
one document, also uniquely linked to its HR certification. The record stores:

- PDF bytes and their SHA-256 hash;
- document type/version and renderer version;
- generation time and generating account;
- application/revision/certification references;
- the historical evidence JSON and its database-validated SHA-256 hash.

The database requires matching finalized submission, certification, signatures and
route evidence. It validates PDF header/size and hashes, and rejects updates,
deletions, truncation and duplicate application/certification documents.

Generation authorizes the caller and locks the application before checking for a
stored copy. Concurrent employee/HR requests serialize at that lock. Repeated
requests return the same stored identifier, bytes, hash and generation time;
they do not rerender or add another generation audit. Rendering, storage or audit
failure leaves no document behind. PDF generation never posts another deduction
or changes finalized workflow evidence.

## Access and screens

The owning eligible employee and the exact routed, currently authorized HR user
can generate and retrieve a finalized document. Unrelated employees/HR, generic
administrators, Department Heads and executive roles receive no access merely
because of their role. Disabled accounts or revoked roles lose access. Historical
HR access follows the existing finalized-case policy; retiring the authority
assignment does not substitute another user or erase the original HR user's
authorized historical access.

Both route families provide the same operations:

| Route suffix under `/my/leave/{id}` or `/hr-certification/leave/{id}` | Operation |
| --- | --- |
| GET `/form6` | Generate screen or immutable document details |
| POST `/form6` | CSRF-protected generation; repeat returns the stored document |
| GET `/form6/pdf` | Inline PDF for viewing and printing |
| GET `/form6/download` | Attachment download |

The controller selects the access path from Spring's matched route. Actor,
document version, bytes, evidence and timestamps are never bound from form fields.
Responses use `Cache-Control: no-store`; PDF responses include content disposition
and `X-Content-SHA256`. A finalized application with no generated document returns
404 for PDF/download until generation. Earlier workflow states cannot generate.

## Milestone 1 prospective completeness (V19)

Starting checkpoint: `18aaa6c`, with 755 passing tests. V1–V18 are unchanged.
Additive V19 preserves every legacy record and stored PDF/hash without backfill.
Renderer `CSC6-2020-layout-2` applies only when creating a document that has never
been generated; repeated generation still returns the stored immutable copy.

HR maintains attested agency name and authority printed names/titles at
`/hr-form6-configuration`, with verification references, verifier/time and audit
events. Generic administrators cannot maintain these HR-attested facts. Optional
address/logo fields are not added because none were approved. Existing submitted
department identity remains Form 6 field 1.

Database triggers capture the configured officer identity at each Head,
Mayor/Vice Mayor and HR signing action, with actor, authority type, route and
signature time. The snapshots are append-only and can only originate from the
signing trigger. No later mutable account, employee or configuration lookup
supplies printed historical names. Unconfigured facts remain explicitly missing;
HR must configure verified agency/officer facts before using the complete form
for real records. Configuration is not retroactive to signatures already made.

At HR certification, both verified effective VL/SL account balances are captured.
Each records account ID, known/missing state, balance before, this application's
charge and balance after. The selected account receives the existing certified
charge; a known uncharged account has zero charge and identical before/after
balances. A missing or not-yet-effective account has unknown values, never zero.
All monetary/credit arithmetic uses `BigDecimal`/PostgreSQL numeric. The HR review
and signing challenge include both balances and agency name; changed values
require a fresh signing review. The certification trigger stores final values
atomically with the deduction and signature, under the existing serializable
transaction. "Total Earned" retains the available-balance interpretation above.

New PDF evidence includes these prospective snapshots, the signed supporting
manifest and immutable HR review references. Database validation requires exact
matching evidence. Existing historical evidence and PDFs are not rewritten.
See [supporting documents](SUPPORTING_DOCUMENTS.md) for configured requirements,
private access, file limits, review/replacement semantics and remaining policies.

### Historical and continuing limitations

- Historical agency name/address/logo, receipt stamp, verified authority printed
  names/titles and the second leave-account balance were not captured. The PDF
  explicitly identifies them as unrecorded; account labels are not represented as
  verified printed names. Nothing is guessed from current mutable records.
- The renderer reproduces the Form 6 section structure and adds provenance; it
  does not embed the official blank PDF or reproduce its reverse-side instructions.
  HR must review printed layout and filing acceptance during UAT.
- Electronic signature images and hashes do not constitute a PKI digital signature
  or establish legal acceptance of the local electronic-signature process.
- Generation is limited to the current finalized ordinary VL/SL workflow. It does
  not add leave-type eligibility, disapproved-case documents or notices.
- The embedded font supports the tested Latin names/diacritics. Unsupported glyphs
  block generation without saving a partial document; they are not silently replaced.
- A generated document cannot be overwritten. Corrections/version replacement
  require a separately approved future policy and migration/workflow.

## Milestone 1 final verification (V19)

Certified September 17, 2026, from clean WIP commit `4db0cbf`.
The locally retained reports initially covered the earlier 755-test checkpoint;
the reported previous 804-test run was not available for inspection. A new clean
full run therefore established the result for this checkout rather than assuming
the earlier run or its source chronology.

| Suite | Previous | New | Final | Failures/errors/skips |
|---|---:|---:|---:|---|
| Unit/MVC | 252 | 15 | 267 | 0/0/0 |
| PostgreSQL integration | 503 | 34 | 537 | 0/0/0 |
| Total | 755 | 49 | 804 | 0/0/0 |

The final focused set passed all **49** cases: `SupportingFileTest` 15,
`HrCompletenessIT` 29, `SupportingRequirementsIT` 4 and
`HrCompletenessMigrationIT` 1. The clean full suite then passed all 804 cases,
including existing employee, HR-finalization, launch-scope and all 27 Form 6
document regressions. Previous cases remain intact; the existing serialization
guard test only updates its latest-migration version/count assertion to 19.

V19 is the only migration added since `18aaa6c`; V1-V18 are unchanged. Fresh
schemas migrated and validated through V19. The populated V18-to-V19 test
preserved historical rows and stored PDF bytes/hash exactly, with no fabricated
prospective snapshots or supporting manifests. Delayed new PDF generation uses
captured agency/officer identities and both certification balances, retaining
unknown values separately from zero after later mutable configuration changes.

No Java or test source changed during this verification. One logging correction
was necessary: the PC's general debug mode caused Spring MVC to print a byte-array
download response. `HttpEntityMethodProcessor` is now explicitly INFO while
PDFBox remains OFF. The final focused and full logs contain no PDFBox parser
diagnostics, response-byte dumps, tested input-content markers or database
credential. The initial diagnostic involved fictional test bytes only and remains
in an ignored local log. This is a check of the exercised paths, not a malware scan.

Commands used the repository-local Maven with `-Dmaven.repo.local=.m2` and the
existing loopback `TEST_DATABASE_*` settings. Final focused selection:
`verify -Pintegration -Dtest=SupportingFileTest -Dit.test=HrCompletenessIT,HrCompletenessMigrationIT,SupportingRequirementsIT`.
Full verification: `clean verify -Pintegration`. Both ended **BUILD SUCCESS**.
The rebuilt executable contains Spring Boot `JarLauncher`, entry point
`gov.lgu.hrmis.HrmisApplication`, V19 and the final logging configuration.

`git diff --check` passed. The 32-file milestone change set was reviewed for
secrets, real employee/medical data and generated artifacts; none is intended
for commit. `/target/`, `/uploads/`, `/.tools/` and `/.m2/` remain ignored.
Logs are `.tools/milestone1-final-focused.log` and `.tools/milestone1-full.log`;
latest XML reports are under `target`. Verification changed only
`src/main/resources/application.yml`, this document, `SUPPORTING_DOCUMENTS.md`
and `readme.md`. No commit was created.

**Milestone 1: COMPLETE for the defined implementation and verification scope.**
HR must still approve mandatory categories, evidence sufficiency and rejected-file
resolution. Legal/privacy/records officers must decide retention/disposal, medical
data access and disclosure, printed Form 6 acceptance and electronic-signature
acceptance. No malware scanner or retention purge is implemented. Milestone 2,
deployment, backup and cutover work has not started.

Suggested final commit: `fix: suppress document response diagnostics and certify HR completeness`

## Original Form 6 verification (V16)

Verified September 16, 2026:

- **27 Form 6 document cases + 1 fresh-schema migration case: 28 new tests.**
- **645 total: 237 unit/MVC + 408 PostgreSQL; 0 failures, 0 errors, 0 skips.**
- All **617 previous tests** remain passing, with their source files unchanged.
- Fresh V1–V16 migration and validation passed. V1–V15 are unchanged.
- Focused `-Pintegration -Dtest=SignatureImageTest -Dit.test=Form6DocumentIT,Form6MigrationIT verify` passed.
- Full `-Pintegration clean verify` passed and built the executable Spring Boot JAR.
  The archive's launcher, application entry point, Form 6 classes/template, V16
  migration and PDFBox dependencies were inspected.
- `git diff --check` and new-file whitespace review passed. No changes were committed.

Tests cover finalized-only access, routed HR/employee paths, unrelated roles,
forged IDs/fields, CSRF, disabled/revoked accounts, repeated/concurrent generation,
historical values after mutable-record changes, metadata/hashes, all four embedded
signature images (including pixel comparison), immutable database records,
storage/audit rollback, long Unicode text pagination and unsupported-glyph failure.
The initial focused run found an HR route-selection defect, corrected by using
Spring's matched route. The existing renderer/storage design and V16 were retained.

Maven ran directly from the repository-local installation with
`-Dmaven.repo.local=C:/hrmosystem/.tools/m2` and the existing loopback
`TEST_DATABASE_*` configuration. Each integration class uses an isolated schema.
The declared PDFBox dependency and standard Maven clean plugin initially needed
build-time downloads; focused verification then passed offline. No verification
wrapper or ExecutionPolicy Bypass was used.

Logs are ignored at `.tools/form6-focused-build.log` and
`.tools/form6-full-build.log`; XML reports are under `target`. The fictional
`target/form6-review/fictional-form6.pdf` and first-page image were generated for
review; the first page was visually inspected for readable fields/signatures.
All generated artifacts, downloaded dependencies, tools, logs and local credentials
remain ignored. Intended files contain no secrets or private employee data.

No attendance, payroll, deployment or unrelated UI redesign is included.
