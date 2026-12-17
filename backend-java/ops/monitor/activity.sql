-- Only explicit display fields leave the database. No raw audit JSON or document bytes.
BEGIN READ ONLY;
SET LOCAL statement_timeout = '3s';
SET LOCAL search_path = hrmis, pg_catalog;
SELECT json_build_object(
 'safeRole', NOT r.rolsuper AND NOT r.rolcreatedb AND NOT r.rolcreaterole AND NOT r.rolbypassrls
    AND NOT EXISTS (SELECT 1 FROM pg_database d WHERE pg_has_role(current_user,d.datdba,'USAGE'))
    AND NOT EXISTS (SELECT 1 FROM pg_namespace n WHERE n.nspname='hrmis' AND pg_has_role(current_user,n.nspowner,'USAGE')),
 'schemaVersion',(SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1)
) FROM pg_roles r WHERE r.rolname=current_user;
WITH recent AS (
 SELECT id,created_at,actor_user_id,entity_type,entity_id,action,
   CASE WHEN action IN ('SUPPORTING_DOCUMENT_UPLOADED','SUPPORTING_DOCUMENT_REVIEWED') THEN after_data->>'documentId' END AS document_id,
   CASE WHEN action='SUPPORTING_DOCUMENT_REVIEWED' AND after_data->>'decision' IN ('ACCEPTED','REJECTED')
     THEN after_data->>'decision' END AS decision
 FROM audit_logs WHERE action IN (
 'LOGIN_SUCCESS','LOGIN_FAILURE','LOGOUT_SUCCESS','PASSWORD_CHANGED','PASSWORD_RESET','EMERGENCY_ACCOUNT_RECOVERED',
 'DRAFT_CREATED','SUBMITTED','EMPLOYEE_RESUBMITTED','DEPARTMENT_HEAD_RETURNED','DEPARTMENT_HEAD_RECOMMENDED',
 'DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL','APPROVING_AUTHORITY_APPROVED','APPROVING_AUTHORITY_DISAPPROVED',
 'HR_CERTIFIED_FINALIZED','SUPPORTING_DOCUMENT_UPLOADED','SUPPORTING_DOCUMENT_REVIEWED')
 ORDER BY created_at DESC,id DESC LIMIT 100
)
SELECT coalesce(json_agg(row_to_json(display) ORDER BY display.time DESC,display.id DESC),'[]'::json)
FROM (
 SELECT a.id,a.created_at AS time,left(coalesce(u.username,'Unknown account'),100) AS username,
  coalesce((SELECT string_agg(r.code,', ' ORDER BY r.code) FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=a.actor_user_id),'Unknown') AS role,
  a.action, CASE WHEN a.entity_type='LEAVE_APPLICATION' THEN a.entity_id END AS application, a.decision,
  CASE WHEN d.category IN ('MEDICAL_CERTIFICATE','AFFIDAVIT','TRAVEL_AUTHORITY','OTHER_REQUIRED_SUPPORT') THEN d.category END AS category
 FROM recent a LEFT JOIN user_accounts u ON u.id=a.actor_user_id
 LEFT JOIN leave_supporting_documents d ON d.id::text=a.document_id AND d.application_id=a.entity_id
) display;
ROLLBACK;
