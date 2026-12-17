# Repository guidance

## Project map

- This is the Municipality of Anda Online Travel Order System: a React, TypeScript, and Vite frontend backed by Supabase Auth and PostgreSQL.
- `src/App.tsx` owns the home, tracking, `/CSM` (`/csm`), and admin routes. Public application, tracking, CSM survey (`CsmSurvey.tsx`), and admin screens (`AdminDashboard.tsx`, `CsmResponsesTab.tsx`) live in `src/components/`.
- `src/services/travelOrderService.ts` is the frontend's Supabase boundary; shared models are in `src/types/travelOrder.ts`.
- `supabase/schema.sql` is the full schema reference; incremental hosted database changes belong in `supabase/migrations/` (applied automatically by CI on push to `main`, so manual SQL Editor pastes are not needed).
- `.github/workflows/supabase-migrations.yml` applies migrations on `main` after the one-time baseline is recorded and the `SUPABASE_MIGRATIONS_READY` Actions variable is enabled.
- `src/styles.css` contains responsive and print layouts. Keep name-search results readable on mobile as cards and on larger screens as a table.

## Security invariants

- Preserve applicant-name search. The public name-search RPC may return only a reference number, applicant name, status, and submission date. Never return a tracking token, database ID, or full travel details from name search.
- A tracking token is a bearer credential. Do not put it in search results, logs, analytics, or public URLs other than the private tracking link intentionally issued to the applicant.
- Full application details and correction resubmission require the private tracking token. Approved Travel Orders may be printed from name-search results through the narrow, audited print RPC, which returns only fields required for the official document.
- Applicants may download/print each approved Travel Order once across the private tracking link and name-search paths. Active HR/Admin users remain able to download/print without a limit.
- Never put a Supabase `service_role` key or a deployment proxy credential in frontend code, tracked files, build output, or examples. Use ignored local environment files for local credentials; `.env.example` must contain placeholders only.
- `SECURITY DEFINER` RPCs must use a fixed `search_path`, validate input, and enforce the caller's authorization internally. Explicitly revoke default `PUBLIC` execution and grant only the intended roles.
- Keep direct table access protected by RLS. Admin mutations belong in guarded RPCs, and audit records are written by the database functions.
- New-submission desktop alerts use a private Supabase Realtime Broadcast channel restricted to active admins. The event may contain only the reference number; never broadcast the tracking token or full travel-order row.
- Target numbering behavior: assign official Travel Order numbers at HR approval using the Asia/Manila calendar year. Mayor and Vice Mayor share a sequence; if the year has no numbered order yet, the first approval gets `0001-YYYY`.
- CSV exports must continue escaping spreadsheet formula prefixes.
- `public.csm_responses` allows public `INSERT` (`anon`, `authenticated`) and restricts `SELECT` via RLS to active `admin_users` (no `UPDATE` or `DELETE` grants/policies for `anon` or `authenticated`).
- Editing approved Travel Orders must go through `admin_update_approved_order` (`SECURITY DEFINER`, active-admin-only, `APPROVED`-only guard, writes `APPROVED_ORDER_EDITED` to `audit_logs`, and preserves `travel_order_number`, `reference_number`, and yearly sequence counters).
- Cancelling approved Travel Orders must go through `admin_cancel_approved_order` (`SECURITY DEFINER`, active-admin-only, `APPROVED`-only guard, requires cancellation remarks, writes `APPROVED_ORDER_CANCELLED` to `audit_logs`, and preserves `travel_order_number` and sequence counters; `CANCELLED` orders cannot be printed as valid).
- Updating signing authority (`MAYOR`, `VICE_MAYOR`, or `ACTING_MAYOR` with custom name) must go through `admin_update_signing_authority` (`SECURITY DEFINER`, active-admin-only, blocks `REJECTED`/`CANCELLED` orders, refreshes `signatory_name_snapshot`/`signatory_title_snapshot`, and writes `SIGNING_AUTHORITY_UPDATED` to `audit_logs`).
- Never deploy or change hosted Supabase state unless the user explicitly requests it. SQL changes in `supabase/schema.sql` are not live until applied to the hosted project.
- When staging future SQL in `supabase/pending_migrations/`, move it into `supabase/migrations/` only after confirming the hosted baseline, and give it a timestamp later than the latest recorded migration.

## Working and verification

- Install dependencies with `npm install` and run the development server with `npm run dev`.
- Run the production type-check and bundle with `npm run build` (`tsc && vite build`). There is no test script currently defined in `package.json`.
- Netlify and Vercel serve the Vite `dist` output. `deploy.bat` uses the authenticated Netlify CLI to trigger a build from the GitHub-connected production branch; it does not upload uncommitted local files.
- Update this guide when architecture, security boundaries, deployment behavior, or key product constraints change so future coding sessions have a reliable handoff.

## `feat/hrmis-leave` branch isolation

- This branch is frozen from changes to `supabase/`, `.github/workflows/supabase-migrations.yml`, `src/services/travelOrderService.ts`, `src/types/travelOrder.ts`, and the Travel Order / CSM components (`AdminDashboard.tsx`, `CsmSurvey.tsx`, `CsmResponsesTab.tsx`, and `TrackingPage.tsx`). Leave Management uses the separate Java 21 / Spring Boot API under `backend-java/` (the former Python service under `backend/` was removed on 2026-12-17).
- Keep all Leave, Employee, and Calculator HTTP calls in `src/services/apiClient.ts` and `src/services/leaveService.ts`; do not route them through the Supabase Travel Order service. The browser API base is configured by `VITE_API_BASE_URL` and defaults to local Docker at `http://localhost:8000/api/v1`.
- Local services are started from the repository root with `docker compose -f infra/docker-compose.yml up --build`. Compose builds `backend-java/`, mounts fresh `hrmis_java_data`, and binds PostgreSQL/API only to `127.0.0.1:55432` / `127.0.0.1:8000`. Copy root `.env.example` to ignored `.env`; examples must remain placeholders only.
- Java development from `backend-java/` requires Java 21; run `mvnw.cmd test` on Windows (or `./mvnw test` on Unix). The React verification command remains `npm.cmd run build` from the repository root.
- **Verification & test gate (mandatory for all future work on this branch):** Never claim a feature or fix is complete or passing based only on `test-compile` or static inspection. Every new or modified `/api/v1/**` endpoint, workflow state change, calculation, or security boundary must include automated JUnit/MockMvc or integration tests in `backend-java/src/test/java/` (starting with `LeaveApiContractTest.java`), and the agent must actually execute `.\mvnw.cmd test` (and `.\mvnw.cmd -Pintegration verify` when Docker/Postgres is touched), `npm.cmd run build`, and `git diff --check`, reporting exact pass/fail/skipped counts. Any unexecuted suite must be explicitly labeled `UNVERIFIED`.
- Keep Flyway migrations V1–V20 immutable; add schema changes as V21+. CSC values/calculations use exact verified `BigDecimal` lookup rows only; do not interpolate unlisted values. Review policy configuration with HR before official use.
- The React SPA uses `/api/v1`, credentialed session cookies, `XSRF-TOKEN` / `X-XSRF-TOKEN`, and exact local CORS origins `http://localhost:5173` and `http://127.0.0.1:5173`. Keep the session cookie HttpOnly, SameSite=Lax, and Secure=false only in the local profile.
- Preserve the Travel Order security invariants above while working on this branch. Do not deploy the Java service or change hosted Supabase / Netlify / Vercel state unless separately requested.

## Current handoff

- Name search remains enabled and can print approved Travel Orders without the private token; full details and correction requests still require the tracking link/token.
- The current local mobile improvement renders name-search matches as compact cards below 640px; larger screens retain the table.
- The admin dashboard supports Chrome desktop notifications for newly submitted applications. The notification migration is confirmed applied to hosted Supabase.
- The hosted production schema baseline is `supabase/migrations/20261127021044_remote_schema.sql`; the Supabase CLI confirmed it is recorded locally and remotely.
- The notification migration `supabase/migrations/20261127021200_admin_submission_notifications.sql` is recorded as applied remotely.
- The annual-numbering migration `supabase/migrations/20261127031700_reset_to_number_yearly_manila.sql` replaces the `admin_approve_order` RPC used by the frontend. It targets the shared yearly sequence and `0001-YYYY` on the first approval of a Manila calendar year. Verify its remote migration status before relying on the reset.
- `.github/workflows/supabase-migrations.yml` is on `main`, and `SUPABASE_MIGRATIONS_READY=true` is configured. Keep the required GitHub Actions secrets in GitHub; never put them in the repo. Check the remote migration list after deployment.
- Applicant one-download enforcement in `supabase/migrations/20261201090000_limit_applicant_travel_order_download.sql` was confirmed applied to hosted Supabase on 2026-12-01. Applicants are limited to one download per approved order; active HR/Admin users remain unlimited.
- Docker Desktop and WSL were installed locally, and the Supabase CLI successfully pulled the baseline.
- Project migrated to this PC with Node.js LTS (`v26.14.0`), `npm` cache/prefix on drive `E:` (`E:\npm-cache`, `E:\npm-global` with `netlify-cli` and `supabase`), and PortableGit on `E:\Tools\Git`.
- `CSM` branch (`ef921aa`, `c7ab878`) was merged into `main`, and follow-up updates were committed and pushed to `origin/main` (`3148523`):
  - ARTA Client Satisfaction Measurement (CSM) survey at `/CSM` (`/csm`) with `8.5" × 13"` 1-page print layout, age (`1–120`) and `Service Availed` validation, `Asia/Manila` default date, compact mobile SQD table (`<= 640px`, `table-layout: fixed`) with side-by-side `Control No:` and upper-right ARTA box, and `@media print` suppression of injected Netlify/non-`#root` footer widgets.
  - HR **CSM Surveys** tab (`CsmResponsesTab.tsx`) with response listing, Refresh, CSV export, and read-only **View / Print** (isolated from Travel Order `printOrder` and admin UI during print).
  - HR **EDIT APPROVED ENTRY** workflow (`admin_update_approved_order`) for `APPROVED` Travel Orders.
  - HR **MARK AS CANCELLED** workflow (`admin_cancel_approved_order`) for last-minute cancelled `APPROVED` Travel Orders, plus `Cancelled` status badge, counter card, and filter (`CANCELLED`).
  - Merged `For Verification` and `Verified` into the **Pending Applications** counter card and status filter (`PENDING_GROUP`) in `AdminDashboard.tsx`.
  - Editable **Signing Authority** in the HR Review modal (`admin_update_signing_authority`) for both pending and approved orders, including a 3rd `ACTING_MAYOR` option with a custom Acting Municipal Mayor name preserved through `admin_approve_order` and `TrackingPage.tsx` correction resubmission.
  - Travel Order CSV export (`exportOrdersToCsv` in `src/utils/formatters.ts`) outputs 6 ordered columns: `TO#`, `Date Applied`, `Date of travel` (`MM/DD/YY` or `MM/DD-DD/YY`), `Name`, `Purpose`, and `Place/Destination`.
- Hosted Supabase migrations `20261207132500_create_csm_responses.sql`, `20261207133200_grant_csm_responses.sql`, `20261207140000_admin_update_approved_order.sql`, `20261214131500_add_cancelled_travel_order_status.sql`, `20261214132500_admin_update_signing_authority.sql`, and `20261214135500_add_acting_mayor_signing_authority.sql` are all confirmed applied remotely (`supabase migration list --remote`, all 10 migrations synced), `supabase/schema.sql` is synced with all 6 migrations (committed locally, not pushed to `origin/main` yet to save Netlify credits), and `csm_responses` test entries were wiped.

## Codex

### Session record — 2026-12-17 (Asia/Manila)

This section records repository work completed by Codex on feat/hrmis-leave. For future work on this branch, add a dated entry here describing the requested outcome, repository changes, commands and their results, external state changes (if any), and work that could not be verified.

#### Requested outcome and boundaries

- Scaffold Phase 1 of Leave Management as a Python 3.13, FastAPI, Pydantic v2, SQLAlchemy 2, Alembic, PostgreSQL, and pytest service alongside the existing React, TypeScript, and Vite app.
- Preserve the live Travel Order and CSM systems. No files in supabase/, .github/workflows/supabase-migrations.yml, src/services/travelOrderService.ts, src/types/travelOrder.ts, or the existing Travel Order / CSM components were changed.
- Keep all new Leave Management API traffic separate from Supabase, with local-only Docker ports and placeholder-only environment examples.
- Exclude leave monetization. No monetization UI, endpoint, calculation, or ledger workflow was added.
- No hosted Supabase, Netlify, or Vercel state was changed. No deploy, database push, commit, or push was performed.

#### Repository changes

#### Exact paths added or modified

- Modified: .env.example, .gitignore, AGENTS.md, src/App.tsx, and src/styles.css.
- Added infrastructure and backend configuration: infra/docker-compose.yml; backend/.env.example, backend/Dockerfile, backend/README.md, backend/pyproject.toml, and backend/alembic.ini.
- Added Alembic files: backend/alembic/env.py, backend/alembic/script.py.mako, and backend/alembic/versions/20261217090000_leave_module_baseline.py.
- Added backend application files: backend/app/__init__.py, backend/app/main.py, backend/app/api/__init__.py, backend/app/api/v1/__init__.py, backend/app/api/v1/auth.py, backend/app/api/v1/dependencies.py, backend/app/api/v1/employees.py, backend/app/api/v1/leave.py, backend/app/api/v1/router.py, backend/app/core/__init__.py, backend/app/core/clock.py, backend/app/core/config.py, backend/app/core/roles.py, backend/app/core/security.py, backend/app/db/__init__.py, backend/app/db/base.py, backend/app/db/seed.py, backend/app/db/session.py, backend/app/models/__init__.py, backend/app/models/entities.py, backend/app/schemas/__init__.py, backend/app/schemas/auth.py, backend/app/schemas/common.py, backend/app/schemas/department.py, backend/app/schemas/employee.py, backend/app/schemas/leave.py, backend/app/schemas/user.py, backend/app/services/__init__.py, backend/app/services/csv_export.py, backend/app/services/leave_calculator.py, backend/app/services/leave_service.py, backend/app/services/policy_data.py, and backend/app/services/sequences.py.
- Added backend tests: backend/tests/conftest.py, test_api.py, test_leave_calculator.py, test_postgres_concurrency.py, and test_services.py.
- Added frontend files: src/components/leave/EmployeeLeaveCard.tsx, src/components/leave/EmployeeRoster.tsx, src/components/leave/LeaveApplications.tsx, src/components/leave/LeaveCalculator.tsx, src/components/leave/LeaveDashboard.tsx, src/components/leave/MonthlyBatchClose.tsx, src/services/apiClient.ts, src/services/leaveService.ts, src/types/leave.ts, and src/utils/decimal.ts.

#### Implementation summary by area

- Root configuration: updated .env.example with the local Vite API URL and PostgreSQL password placeholder; updated .gitignore for backend and local environment artifacts; added this branch’s isolation and handoff guidance to AGENTS.md.
- Local infrastructure: added infra/docker-compose.yml for PostgreSQL 16 and the API, using a named database volume, Asia/Manila time zone, and loopback-only host ports. Added the Python 3.13 API backend/Dockerfile, backend dependency metadata in backend/pyproject.toml, backend placeholder settings in backend/.env.example, and setup notes in backend/README.md.
- Database and models: added an Alembic baseline and environment under backend/alembic/; SQLAlchemy models cover departments, employees, users, document sequences, audit logs, leave types, verified CSC lookup rows, applications, and the leave ledger. The migration adds event and numeric constraints, partial unique indexes for opening balances and monthly ledger events, and PostgreSQL append-only triggers for audit and ledger rows. An ORM guard also rejects audit and ledger mutation in non-PostgreSQL test runs.
- Backend security and API: added Asia/Manila clock helpers, Argon2id password hashing, JWT sessions in HTTP-only cookies, role checks, department and employee scoping, and authenticated /api/v1 endpoints for login, employees, departments, leave types, calculations, applications, approvals, cancellation, printing, ledgers, opening-balance imports, monthly batches, and audit logs. CSV exports escape spreadsheet formula prefixes. The API has no anonymous leave search endpoint.
- Leave workflow and accounting: implemented draft, submit, HR certification, department recommendation, approval or disapproval, signing-authority snapshots, yearly Manila-based leave numbering, HR Admin cancellation with a compensating reversal and audit entry, pending-credit reservations, and idempotent monthly close. HR startup seeding inserts only missing rows so restarts preserve configured leave types and lookup verification flags.
- Policy calculations: implemented Decimal calculations at three-decimal precision, VL/SL accrual and balance summaries, SL-to-VL fallback, non-covered JO/COS handling, forecast horizons, exact service-day, LWOP, hour, and minute table lookups, and a UI panel that identifies the exact verified rows applied. The monthly batch preview presents the base accrual and LWOP adjustment separately, avoiding double counting.
- Frontend: added src/services/apiClient.ts, src/services/leaveService.ts, src/types/leave.ts, and src/utils/decimal.ts; added lazy /leave routing in src/App.tsx; and added the Leave dashboard, calculator and forecast, roster and opening-balance importer, application workflow and CS Form No. 6 print view, monthly batch close with attendance CSV template, employee ledger card and print view, and isolated print/responsive rules in src/components/leave/ and src/styles.css.
- Regression coverage: added backend/tests/conftest.py, test_leave_calculator.py, test_services.py, test_api.py, and optional PostgreSQL row-lock coverage in test_postgres_concurrency.py. Coverage includes policy table boundaries, Decimal arithmetic, forecast warnings, annual forced-leave cap, Wellness Leave effective date, JO/COS contract rule checks, monthly batch idempotency, reservations, approval/cancellation/reversal, Manila year rollover, RBAC, confidentiality masking, print restrictions, opening-balance adjustments, audit immutability, and CSV formula escaping.

#### Policy source check and implementation decisions

- Consulted the official [CSC MC No. 41, s. 1998 PDF](https://www.csc.gov.ph/phocadownload/userupload/irmo/mc/1998/mc41s1998.pdf). Its Rule XVI, Section 27 service-day schedule gives 1.250 for 30 service days; the circular labels the hours/minutes conversion as Table II, where 8 hours equals 1.000 and 60 minutes equals 0.125. This differs from the table labels and 30-day value in the supplied feature description. Seeded values and UI labels follow the published CSC document, and only published rows are accepted.
- Consulted the official [CSC MC No. 01, s. 2026](https://csc.gov.ph/downloads/memorandum-circulars/category/548-2026?download=3464%3Amc-no-01-s-2026) for Wellness Leave settings. The service enforces its configured effective date, annual cap, consecutive-day cap, filing notice, and confidentiality rules.
- Forced Leave checks the posted 10.000 VL threshold and five-day annual limit. Opening-balance adjustments may be signed positive or negative, require remarks, and require an existing opening balance. Unsupported JO/COS contract rules do not enable standard applications or accrual. Sensitive purpose text is masked based on each leave type’s confidentiality configuration.
- No monetization terms or formulas were found in the Leave implementation search.

#### Verification and remaining environment limitation

- npm.cmd run build passed (tsc && vite build); the Leave dashboard is emitted as a separate lazy chunk. The final recorded build reported 1,641 modules transformed and completed successfully.
- git diff --check passed. Git reported a line-ending notice for .env.example (LF may become CRLF on a later Git write), not a whitespace error.
- The protected-path diff check returned no changed files under the prohibited Supabase, workflow, or Travel Order / CSM paths.
- python -m pytest could not start because Windows reported that python.exe could not be accessed. py -3.13 -m pytest could not start because py is not installed or on PATH. No Python test ran.
- The Docker CLI was unavailable in the shell, so Docker Compose startup and PostgreSQL migration execution were not verified.
- No Python runtime was installed during this session. Backend tests and container startup remain the outstanding local verification steps.
- For this documentation request, reread AGENTS.md and checked branch status and added-file inventory, appended this Codex record, reviewed the result, and removed the trailing blank line flagged by the first diff check.

### Follow-up review fixes — 2026-12-17

#### Approved fixes applied

- Restored placeholder VITE_SUPABASE_URL and VITE_SUPABASE_ANON_KEY above the Leave API and local PostgreSQL placeholders in .env.example.
- Applied the JSON ledger endpoint’s can_view_remarks rule to CSV ledger exports, including an API regression test for DEPT_HEAD, APPROVER, and HR_ADMIN behavior.
- Changed the API client to format Pydantic validation arrays as field-path and message pairs joined with semicolons.
- Extended CSV formula detection to recognize formula characters following leading whitespace/control characters while preserving the existing tab/carriage-return protection; added regression cases.
- Removed leave-print-mode from document.body in the LeaveDashboard effect cleanup.
- Changed monthly attendance conversion to split cumulative minutes into 480-minute days, verified remaining hours, and verified remaining minutes. Added tests for 480, 485, 540, and 1,020 minutes.
- Added ck_approved_leave_has_document_number to the SQLAlchemy LeaveApplication model and Alembic baseline: an APPROVED row must have a non-null document_number. Added a database-constraint regression test.

#### Additional requested evidence

- The approved-document guard is present in backend/app/models/entities.py:162 and backend/alembic/versions/20261217090000_leave_module_baseline.py:137; its regression test is backend/tests/test_services.py:178.
- Print DTO masking: backend/app/api/v1/leave.py:47-50 masks the dedicated confidential remarks and sensitive purpose for non-owners; backend/app/api/v1/leave.py:172-176 permits printing only APPROVED applications within employee scope. The DTO is backend/app/schemas/leave.py:98-113.
- Audit-log masking is partial: application before_json/after_json currently contain status, leave type code, document number, or signing authority, not the dedicated confidential_remarks field (backend/app/services/leave_service.py:136, 181, 209, 235). However, transition remarks and cancellation remarks are stored raw at lines 181 and 235; ledger reversal remarks also include cancellation text at line 233. The audit endpoint returns before_json, after_json, and remarks unchanged to HR_ADMIN/SYSTEM_ADMIN at backend/app/api/v1/leave.py:275-277. Those free-text values are not masked.
- Opening-balance import rejects a second OPENING_BALANCE for an employee, records duplicate employees in opening_seen, and requires remarks plus an existing opening balance for OPENING_ADJUSTMENT (backend/app/api/v1/leave.py:221, 239, 243-247). Thus duplicate opening rows are rejected; explicitly marked, remarked adjustments are accepted.
- Monthly batch preview is invalidated by UI edits, but the server has no preview identifier/hash and does not reject a stale preview. The close endpoint calls close_monthly_batch (backend/app/api/v1/leave.py:268); that service recomputes from the submitted payload at backend/app/services/leave_service.py:320-321, then posts. It does not compare the payload with the preview the operator saw.
- Assigning explicit_leave_rule during employee creation is not restricted to HR_ADMIN: backend/app/api/v1/employees.py:27 allows HR_STAFF, HR_ADMIN, and SYSTEM_ADMIN, and backend/app/schemas/employee.py:18 exposes the field. The create audit entry at employees.py:33 omits explicit_leave_rule and there is no remarks field for this assignment. No change was made because this was a read-only evidence request outside the approved fix list.

#### Verification for this follow-up

- npm.cmd run build passed with TypeScript checking and Vite bundling (1,641 modules; Leave dashboard remains a separate chunk).
- git diff --check passed; Git printed only LF-to-CRLF notices for .env.example and AGENTS.md.
- python -m pytest could not run because the Windows Python app alias reported Python was not found. docker --version could not run because docker is not on PATH. The newly added Python tests therefore remain unexecuted.
- The protected-path diff check returned no changes. No hosted or deployment state was touched.

### Session record — Java backend adapter — 2026-12-17 (Asia/Manila)

#### Requested outcome and boundaries

- Salvage `hrmosystem-main/` into `backend-java/` for a Java 21 / Spring Boot 3.5 Leave API, wire the existing React Leave SPA, and preserve Flyway V1–V20 checksums.
- Keep Python `backend/` untouched, do not commit/push/deploy, do not access hosted Supabase, Netlify, or Vercel, and do not modify protected Travel Order / CSM paths.
- Keep the official Form 6 monetization checkbox hardcoded false. Add no monetization calculation, endpoint, or UI.

#### Repository changes

- Added `backend-java/` as a copy of the salvaged Spring Boot project, including V1–V20, Java sources, docs, and Testcontainers integration tests; added Flyway V21 for the additive separation-date, Wellness Leave metadata, monthly batch idempotency, and cancellation-reversal records.
- Added `/api/v1/auth/{csrf,login,logout,me}`, exact-origin credentialed CORS, cookie CSRF protection, SPA CSRF request handling, JSON login throttling, and CSRF-header support plus PATCH helper in `src/services/apiClient.ts`.
- Added API adapters for employee/departments/leave types, leave calculator with 0/3/6/12 forecasts and CSC BigDecimal strings, applications/print gating/cancellation and compensating ledger reversal, ledger CSV/privacy masking, opening-balance CSV import with duplicate adjustment checks, and monthly batch preview/close with locked transactional recomputation, idempotency, and 480-minute decomposition.
- Pointed `infra/docker-compose.yml` at `backend-java/` and the fresh `hrmis_java_data` volume. Both published host ports remain loopback-only.
- API authentication failures use JSON/status responses rather than the server-rendered login redirect; force-password-change accounts receive an API 403. The SPA bootstraps the readable CSRF token and sends it on POST/PATCH.
- Department creation maps an optional employee head to the employee account and creates the audited, role-checked Department Head authority assignment in the same transaction.
- Wellness Leave drafts enforce the effective date, annual and consecutive-day caps, filing notice/emergency rule, and JO/COS block. Sensitive remarks stay in masked DTO fields and are not copied into audit metadata.
- No Python `backend/` files, hosted services, Supabase/Travel Order/CSM protected paths, commits, or pushes were changed.

#### Verification and remaining limitations

- `npm.cmd run build` passed (`tsc && vite build`); Vite transformed 1,641 modules.
- `git diff --check` passed. Git emitted only LF-to-CRLF notices for `.env.example` and `AGENTS.md`.
- The protected-path status check found no changes under the prohibited Supabase, workflow, Travel Order service/types, or Travel Order / CSM component paths.
- SHA-256 comparisons confirmed the copied Flyway V1–V20 files are byte-for-byte identical to `hrmosystem-main/`; V21 is additive.
- `Form6PdfRenderer.java` keeps the official Monetization checkbox argument hardcoded to `false`; no monetization calculation, API, or UI was added.
- Java 21 is installed at `E:\Tools\Java21\jdk-21.0.13.1+2`; Java compilation and test-source compilation are verified with `cd backend-java; .\mvnw.cmd test-compile`. Docker is unavailable in the current shell, so Flyway startup and Testcontainers execution remain unverified. Run `cd backend-java; .\mvnw.cmd test` when Docker is available.
#### Signed React workflow follow-up — 2026-12-17

- Updated `src/components/leave/LeaveApplications.tsx`, `src/services/leaveService.ts`, and `src/types/leave.ts` to use versioned prepare/commit requests. The action modal shows the server-prepared review, collects current-password confirmation, and captures a canvas signature as PNG.
- The canvas exports the exact 600 × 200 `image/png` format required by `SignatureImage`; the commit sends the challenge UUID, password confirmation, and base64 PNG in a JSON request body.
- Added `/api/v1/applications/{id}/{action}/challenge` and signed commit dispatch for `submit`, `recommend`, `disapprove`, `approve`, and `certify`. Commits call the existing `ApplicationSigningService`, `DepartmentHeadSigningService`, `ApprovingAuthoritySigningService`, and `HrCertificationSigningService`, retaining password verification, challenge expiry/recomputation, signature validation, and existing `AuditService` records.
- Corrected the React action order to match Java: employee submission, Department Head recommendation, Approving Authority approve/disapprove, then HR certification. Application DTOs now include the optimistic-lock `version` required by challenge preparation.
- `POST /api/v1/applications/{id}/signing-authority` now resolves the effective assigned authority for the routed approver. It rejects per-application overrides and custom names; the final signed decision uses Java's existing route, role checks, and audit path.
- Java supports configured `MAYOR` and `VICE_MAYOR` authority types; it has no `ACTING_MAYOR` role or signed workflow. The React Leave UI therefore displays the routed authority rather than offering an unsigned authority override.
- Ran `npm.cmd run build` successfully (`tsc && vite build`, 1,641 modules transformed). Java compilation was verified in the later test-compile follow-up below.
- `git diff --check` passed; Git showed only the existing LF-to-CRLF notices for `.env.example` and `AGENTS.md`.
- The requested protected-path `git diff --name-status` was empty, and no protected paths appeared in `git status`.
- No commit, push, deploy, hosted service access, or protected Travel Order / CSM / Supabase edits were performed.
- No hosted or deployment state was changed.

#### Java test-compile fix - 2026-12-17

- Fixed the six Java compilation errors found by `.\mvnw.cmd test-compile`: added the `emergencyFiling()` DTO accessor, qualified the three zero-value ledger fields as `BigDecimal.ZERO`, imported `java.util.Map` for opening-balance import, and set the login throttle status to HTTP 429 without using an unavailable servlet constant.
- Re-ran `.\mvnw.cmd test-compile` with Java 21 and Maven cache at `E:\m2`; it passed, compiling 210 main sources and all 54 test sources. Only existing deprecation/unchecked warnings remain.
- `git diff --check` passed with only the existing LF-to-CRLF notices, and the protected-path `git diff --name-status` check returned no changes.
- No frontend source was changed in this fix. No commit, push, deployment, hosted service access, or protected-path edit was made.

#### Antigravity verification, contract tests, and branch commit — 2026-12-17

- Restored `LoginUrlAuthenticationEntryPoint("/login")` for non-API routes alongside `HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)` for `/api/v1/**` in `SecurityConfiguration.java`, resolving all 3 `SecurityConfigurationTest` failures without weakening API `401` or CSRF/header enforcement.
- Added `/api/v1/**` MockMvc contract and workflow tests in `backend-java/src/test/java/gov/lgu/hrmis/api/LeaveApiContractTest.java` and `LeaveReadAndWorkflowApiTest.java` (covering `/auth/csrf`, `/auth/login`, `/auth/me`, `/leave/calculator` CSC `BigDecimal` + `JOB_ORDER` block + no monetization, `/ledger.csv` formula escaping + `DEPARTMENT_HEAD` remarks masking, `/print`, `/cancel` RBAC/remarks, and `/signing-authority` fail-closed `403`).
- Executed `.\mvnw.cmd test` in `backend-java/`: **306 tests run, 0 failures, 0 errors, 0 skipped** (all 17 unit test classes).
- Executed `npm.cmd run build` (`tsc && vite build`): **PASS** (`1,641 modules transformed`).
- Executed `git diff --check` and `git diff --name-status`: **PASS** (zero edits to protected Travel Order / CSM / Supabase paths).
- Added `backend-java/target/`, `backend-java/.env`, `*.log`, and `*.hprof` to `.gitignore`.
- **UNVERIFIED:** `.\mvnw.cmd -Pintegration verify` (Testcontainers PostgreSQL) could not complete because Docker Desktop (`29.10.2`) left pulled containers (`testcontainers/ryuk:0.12.0` and `postgres:17.11-alpine`) stuck in `Created` state on this host.
- Removed the former Python/FastAPI `backend/` directory and Python-only `.gitignore` entries per user decision to use Java 21 / Spring Boot exclusively.
