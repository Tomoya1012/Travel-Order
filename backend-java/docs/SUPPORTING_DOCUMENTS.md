# Supporting documents for the ordinary VL/SL launch

Milestone 1 resumes from `18aaa6c` (755 verified tests). This is narrow leave
evidence intake, not a general document-management system. The user confirmed
that HR has not yet approved mandatory document rules. No legal threshold is
introduced and uploading does not enable any blocked leave scenario.

## Configurable requirements

`hrmis.supporting.required-vl` and `hrmis.supporting.required-sl` accept
comma-separated category names. Spring environment equivalents are
`HRMIS_SUPPORTING_REQUIRED_VL` and `HRMIS_SUPPORTING_REQUIRED_SL`. Both default
to empty. Configuration applies prospectively to the next applicant signing
review; each submitted revision freezes its requirements and document manifest.
Changing configuration invalidates an outstanding challenge when its required
set changes, and does not rewrite an already signed revision's requirements.

| Category | Meaning |
|---|---|
| `MEDICAL_CERTIFICATE` | HR-approved medical evidence category; no automatic duration threshold |
| `AFFIDAVIT` | HR-approved affidavit category; no automatic substitute rule |
| `TRAVEL_AUTHORITY` | Evidence classification only; abroad VL remains blocked |
| `OTHER_REQUIRED_SUPPORT` | Other evidence explicitly required by approved local policy |

Rules currently apply to all otherwise-supported applications of the configured
VL or SL type. Conditional duration/diagnosis rules are not implemented. HR must
approve a category's purpose and applicability before configuring it. No real
medical documents are included in tests or the repository.

## Access matrix

| Actor | Upload/replace | List/download | Review |
|---|---|---|---|
| Owning eligible employee | Own editable draft or next returned revision | Own application history | No |
| Exact routed eligible HR certifier | No | Pending HR or historically authorized finalized application | Pending current revision only |
| Other employee / unrelated HR | No | No | No |
| Generic System Admin / Head / Mayor / Vice Mayor | No | No | No |

Combined-role accounts must still satisfy the selected route's employee ownership
or HR routing checks. Account/role revocation retains the existing fail-closed
behavior. No public file paths or generic document-by-ID endpoint exist.

## Validation and storage

- PDF, JPEG and PNG only; declared MIME must match detected content.
- Maximum **2 MiB per file**, **3 MiB multipart request**, **10 uploads including
  replacements per revision** (at most 20 MiB of stored file bytes per revision).
- Empty, unreadable and corrupt inputs are rejected. Images are decoded only
  after checking dimensions against a 12-million-pixel limit. PNG chunk CRCs,
  terminator and trailing bytes are checked.
- PDFs must have 1–20 pages, a final EOF marker, no encryption, forms, embedded
  files, scripts, automatic actions or URI actions. Parsing and object traversal
  are bounded where practical. This is **not malware scanning** and cannot prove
  that a file is safe against every PDF/image-reader vulnerability.
- Only a sanitized display basename is retained (100 ASCII characters maximum).
  Original path components and control characters are removed. Downloads use
  safe attachment disposition, `no-store` and `nosniff`.
- PostgreSQL `BYTEA` retains the exact uploaded bytes, with database-checked byte
  size and SHA-256. There is no external file write or orphan filesystem object.
  Metadata records category, revision, validation result, uploader/time and an
  optional replaced-document reference. Contents are not written to audit logs;
  PDFBox diagnostics are disabled because parser messages can include input tokens.
  Spring MVC's response-body logger is held at INFO to prevent byte-array download
  diagnostics even when the application's general debug mode is enabled.
- Signature uploads retain their existing separate 100 KB service limit despite
  the larger multipart ceiling. Multipart buffering is bounded by the request
  limit and configured in memory.

## Review, replacement and immutable evidence

An upload UUID is its retry identifier. Identical retries return the same record;
reuse with different data conflicts. Replacements append another immutable row
linked to the previous file, in the same editable revision/category. All versions
remain listed and privately downloadable. The revision's upload limit includes
replaced files. A draft with retained documents cannot be deleted.

The applicant sees required categories before signing and filenames/hashes in
the signing review. Missing required categories block challenge creation and
submission. The committed manifest must match the reviewed active files; an
upload/replacement between review and signing invalidates the challenge.

Submitted evidence is closed to uploads/replacement. HR records one immutable
accept/reject decision with a mandatory reason, reviewer, timestamp and route.
Identical review retries are idempotent; conflicting decisions cannot overwrite
one another. Every active submitted file, including an optional upload, must be
accepted before certification. Pending or rejected evidence blocks finalization.

A returned-for-correction application uses its next revision for new uploads;
it does not silently reuse earlier documents or reviews. Return for correction
remains the existing Department Head action. **There is no HR return/reapproval
transition:** a rejection at HR remains blocked pending an approved operational
resolution policy. Do not use uploads to bypass signed evidence or invent one.

Application/account locks serialize uploads, signing, review and finalization;
database triggers also enforce editable ownership, revision/count limits,
accepted reviews and immutable rows. Unique keys settle duplicate uploads and
reviews. Upload/review/audit failures roll back together. Finalized Form 6
evidence includes the immutable manifest and review references, not document
contents. Historical finalized PDFs remain byte-for-byte untouched.

## Migration and remaining decisions

Additive V19 creates document/review/manifest tables and prospective Form 6
configuration/snapshot tables. V1–V18 remain unchanged. No legacy document
requirements, names, agency values or second-account balances are fabricated.
Normal application processing fails closed if the document schema is absent.
Only explicitly targeted historical-schema integration fixtures may exercise
the earlier workflow before applying their upgrade.

Before enabling mandatory rules, HR must approve categories, applicability,
evidence sufficiency, reviewers' operating instructions and rejected-evidence
resolution. HR/privacy officers must decide retention, lawful access, medical
information handling, disclosure and eventual disposal. No retention expiry or
purge is implemented. Operational malware controls and database capacity planning
remain necessary; this batch does not implement a scanner, backup or deployment.

Final test accounting is recorded in `FORM6_DOCUMENT.md` after verification.

## Review manifest

The batch changes 32 files:

- Documentation: `docs/SUPPORTING_DOCUMENTS.md`, `docs/FORM6_DOCUMENT.md`,
  `docs/F03_SUPPORTED_LAUNCH_SCOPE.md`, `readme.md`.
- Existing application services: `ApplicationSubmissionWriter.java`,
  `ApplicationUploadAdvice.java`, `Form6DocumentService.java`,
  `Form6PdfRenderer.java`, `HrCertificationService.java`,
  `LeaveApplicationService.java` under `src/main/java/gov/lgu/hrmis/leave/application`.
- New classes in that package: `Form6ConfigurationController.java`,
  `Form6ConfigurationService.java`, `Form6ProspectiveReview.java`,
  `SupportingDocumentController.java`, `SupportingDocumentEvidence.java`,
  `SupportingDocumentService.java`, `SupportingFile.java`.
- Security/configuration: `src/main/java/gov/lgu/hrmis/security/SecurityConfiguration.java`,
  `src/main/resources/application.yml`.
- Migration: `src/main/resources/db/migration/V19__prospective_hr_documents.sql`.
- Templates under `src/main/resources/templates`: `applications/documents.html`,
  `applications/sign.html`, `applications/view.html`,
  `fragments/form6-prospective.html`, `hr-certification/detail.html`,
  `hr-certification/sign.html`, `hr-certification/form6-configuration.html`.
- New tests: `SupportingFileTest.java`, `HrCompletenessIT.java`,
  `HrCompletenessMigrationIT.java`, `SupportingRequirementsIT.java`.
- Existing test: `SerializationGuardIntegrityIT.java` changes only the expected
  latest migration version/count from 18 to 19; its test cases remain intact.
