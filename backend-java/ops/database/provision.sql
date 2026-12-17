-- Run once as database administrator in an EMPTY dedicated application database.
-- Names are fixed deployment identities, not credentials. Set passwords separately with
-- psql \password or the host's secret provisioning system; do not put them in this file.
\set ON_ERROR_STOP on
CREATE ROLE hrmis_release LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
CREATE ROLE hrmis_runtime LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', current_database()) \gexec
SELECT format('GRANT CONNECT ON DATABASE %I TO hrmis_release, hrmis_runtime', current_database()) \gexec
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE SCHEMA hrmis AUTHORIZATION hrmis_release;
REVOKE ALL ON SCHEMA hrmis FROM PUBLIC;
GRANT USAGE ON SCHEMA hrmis TO hrmis_runtime;
ALTER ROLE hrmis_release SET search_path=hrmis;
ALTER ROLE hrmis_runtime SET search_path=hrmis;
-- No membership between identities. Neither identity owns the database.
-- The database administrator retains database ownership and replacement-DB creation.
