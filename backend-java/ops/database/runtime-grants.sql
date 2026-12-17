-- Run as hrmis_release after migration, and after every future release/restore.
-- Explicit grants intentionally do not automatically authorize future tables.
\set ON_ERROR_STOP on
SET search_path=hrmis;
REVOKE ALL ON ALL TABLES IN SCHEMA hrmis FROM hrmis_runtime;
REVOKE ALL ON ALL TABLES IN SCHEMA hrmis FROM PUBLIC;
REVOKE ALL ON ALL FUNCTIONS IN SCHEMA hrmis FROM PUBLIC;
GRANT USAGE ON SCHEMA hrmis TO hrmis_runtime;
GRANT SELECT ON ALL TABLES IN SCHEMA hrmis TO hrmis_runtime;
GRANT INSERT ON departments,positions,employees,user_accounts,user_roles,signing_authorities,
 audit_logs,leave_types,leave_accounts,leave_transactions,work_schedules,work_schedule_days,
 employee_schedule_assignments,official_calendar_days,leave_intake_clearances,leave_applications,
 leave_signing_challenges,leave_applicant_signatures,leave_application_routes,leave_application_events,
 leave_submission_revisions,leave_head_challenges,leave_head_actions,leave_authority_challenges,
 leave_authority_decisions,leave_hr_challenges,leave_hr_certifications,leave_account_posting_guards,
 employee_leave_absence_guards,leave_form6_documents,leave_supporting_documents,leave_supporting_reviews,
 leave_supporting_manifests,leave_form6_prospective_facts,form6_agency_configuration,form6_authority_configuration
 TO hrmis_runtime;
GRANT UPDATE ON departments,positions,employees,user_accounts,signing_authorities,leave_types,
 leave_accounts,work_schedules,work_schedule_days,employee_schedule_assignments,official_calendar_days,
 leave_intake_clearances,leave_applications,signing_authority_guard,employee_schedule_guard,
 leave_account_posting_guards,employee_leave_absence_guards,form6_agency_configuration,form6_authority_configuration
 TO hrmis_runtime;
GRANT DELETE ON user_roles,work_schedule_days,leave_applications TO hrmis_runtime;
GRANT USAGE,SELECT ON ALL SEQUENCES IN SCHEMA hrmis TO hrmis_runtime;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA hrmis TO hrmis_runtime;
-- No TRUNCATE, TRIGGER, REFERENCES, CREATE, ownership, membership or schema-history write grant.
-- Integrity functions remain SECURITY INVOKER; required trigger DML is included above.
