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
