-- Refuse inherited owner/superuser capability before selecting any activity rows.
SELECT NOT rolsuper AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolbypassrls
 AND NOT EXISTS (SELECT 1 FROM pg_database d WHERE pg_has_role(current_user,d.datdba,'USAGE'))
 AND NOT EXISTS (SELECT 1 FROM pg_namespace n WHERE n.nspname='hrmis' AND pg_has_role(current_user,n.nspowner,'USAGE'))
 AND NOT EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                 WHERE n.nspname='hrmis' AND pg_has_role(current_user,c.relowner,'USAGE'))
 AS monitor_safe FROM pg_roles WHERE rolname=current_user
