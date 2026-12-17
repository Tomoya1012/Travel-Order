# Leave Management API

This service is isolated from the Travel Order and CSM Supabase application. It uses the local PostgreSQL service in `infra/docker-compose.yml`; it does not connect to Supabase.

## Local Docker setup

1. Copy the root `.env.example` to ignored `.env` and set a local PostgreSQL password. Copy `backend/.env.example` to `backend/.env` and replace the JWT secret, optional seed administrator values, and current signing authority names. Both examples contain placeholders only.
2. From the repository root, run `docker compose -f infra/docker-compose.yml up --build`.
3. Open the existing Vite app at `http://localhost:5173/leave`. API calls use `VITE_API_BASE_URL` from the root `.env` or default to `http://localhost:8000/api/v1`.

PostgreSQL and API ports bind to loopback only. PostgreSQL data persists in the named `hrmis_leave_data` volume. The API applies Alembic migrations and runs the idempotent policy seed before startup.

## Python development

From `backend/`, install the project and development dependencies. In `backend/.env`, set `DATABASE_URL` to the loopback PostgreSQL address using the same local password as root `.env`; then migrate, seed, and run the API:

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -e ".[dev]"
alembic upgrade head
python -m app.db.seed
uvicorn app.main:app --reload --port 8000
```

Run tests from `backend/` with `pytest`; the default suite uses SQLite. Set `TEST_DATABASE_URL` to a dedicated PostgreSQL 16 test database to also run row-lock concurrency coverage. The fixture creates and drops the test schema, so do not point it at a database containing data you need.

## Policy data

CSC conversion rows are stored in PostgreSQL and seeded from the official CSC MC No. 41, s. 1998 PDF. The circular's printed labels differ from the table names supplied in the feature request: Rule XVI, Sec. 27 contains the service-day and LWOP rows, and the circular labels working-hour/minute conversion as Table II. Exact printed values are kept as `Decimal` values. Missing or non-exact rows are rejected rather than interpolated. Review the policy rows with HR before relying on them for official certification.

Wellness Leave configuration follows CSC MC No. 01, s. 2026. Sensitive remarks are returned only to the employee who owns the application; HR and department views receive no remarks content.
