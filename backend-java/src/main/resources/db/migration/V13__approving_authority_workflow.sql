-- V13 explicitly extends only five V12 workflow CHECK constraints.
-- No tables/data are dropped. Existing snapshot, signature, ownership, FK and uniqueness constraints remain.
ALTER TABLE leave_applications DROP CONSTRAINT leave_applications_status_check;
ALTER TABLE leave_applications ADD CONSTRAINT leave_applications_status_check CHECK(status IN ('DRAFT','PENDING_DEPARTMENT_HEAD','RETURNED_FOR_CORRECTION','PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','DISAPPROVED'));
ALTER TABLE leave_application_routes DROP CONSTRAINT leave_application_routes_authority_type_check;
ALTER TABLE leave_application_routes DROP CONSTRAINT leave_application_routes_check;
ALTER TABLE leave_application_routes ADD CONSTRAINT leave_application_routes_authority_type_check CHECK(authority_type IN ('DEPARTMENT_HEAD','MAYOR','VICE_MAYOR','HR_CERTIFIER'));
ALTER TABLE leave_application_routes ADD CONSTRAINT leave_application_routes_check CHECK(
 (stage='DEPARTMENT_HEAD' AND authority_type='DEPARTMENT_HEAD') OR
 (stage='APPROVING_AUTHORITY' AND authority_type IN ('MAYOR','VICE_MAYOR')) OR
 (stage='HR_CERTIFICATION' AND authority_type='HR_CERTIFIER'));
ALTER TABLE leave_application_events DROP CONSTRAINT leave_application_events_action_check;
ALTER TABLE leave_application_events DROP CONSTRAINT leave_application_events_stage_check;
ALTER TABLE leave_application_events ADD CONSTRAINT leave_application_events_action_check CHECK(action IN ('SUBMITTED','EMPLOYEE_RESUBMITTED','ROUTED_TO_DEPARTMENT_HEAD',
 'DEPARTMENT_HEAD_RECOMMENDED','DEPARTMENT_HEAD_RETURNED','DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL','ROUTED_TO_APPROVING_AUTHORITY',
 'APPROVING_AUTHORITY_APPROVED','APPROVING_AUTHORITY_DISAPPROVED','ROUTED_TO_HR_CERTIFIER'));
ALTER TABLE leave_application_events ADD CONSTRAINT leave_application_events_stage_check CHECK(stage IN ('DEPARTMENT_HEAD','APPROVING_AUTHORITY','HR_CERTIFICATION'));
CREATE TABLE leave_authority_challenges (
 id UUID PRIMARY KEY, application_id UUID NOT NULL, revision INT NOT NULL, application_version BIGINT NOT NULL,
 actor_id UUID NOT NULL REFERENCES user_accounts(id), credentials_version BIGINT NOT NULL,
 action VARCHAR(40) NOT NULL CHECK(action IN ('APPROVE','DISAPPROVE')), remarks VARCHAR(1000),
 days_with_pay NUMERIC(8,3), days_without_pay NUMERIC(8,3), other_particulars VARCHAR(500),
 created_at TIMESTAMPTZ NOT NULL, expires_at TIMESTAMPTZ NOT NULL CHECK(expires_at>created_at),
 FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision),
 CHECK((action='DISAPPROVE' AND remarks IS NOT NULL AND btrim(remarks)<>'' AND days_with_pay IS NULL AND days_without_pay IS NULL AND other_particulars IS NULL)
 OR (action='APPROVE' AND days_with_pay IS NOT NULL AND days_without_pay IS NOT NULL
 AND days_with_pay BETWEEN 0 AND 366 AND days_without_pay BETWEEN 0 AND 366))
);
CREATE TABLE leave_authority_decisions (
 id UUID PRIMARY KEY, application_id UUID NOT NULL, revision INT NOT NULL,
 challenge_id UUID NOT NULL UNIQUE REFERENCES leave_authority_challenges(id),
 route_id UUID NOT NULL REFERENCES leave_application_routes(id), head_action_id UUID NOT NULL REFERENCES leave_head_actions(id),
 actor_id UUID NOT NULL REFERENCES user_accounts(id), authority_type VARCHAR(30) NOT NULL CHECK(authority_type IN ('MAYOR','VICE_MAYOR')),
 action VARCHAR(40) NOT NULL CHECK(action IN ('APPROVE','DISAPPROVE')), remarks VARCHAR(1000),
 days_with_pay NUMERIC(8,3), days_without_pay NUMERIC(8,3), other_particulars VARCHAR(500),
 signed_at TIMESTAMPTZ NOT NULL, stage VARCHAR(40) NOT NULL DEFAULT 'APPROVING_AUTHORITY' CHECK(stage='APPROVING_AUTHORITY'),
 png BYTEA NOT NULL CHECK(octet_length(png) BETWEEN 50 AND 102400),
 sha256 VARCHAR(64) NOT NULL CHECK(sha256=encode(sha256(png),'hex')),
 width INT NOT NULL CHECK(width=600), height INT NOT NULL CHECK(height=200),
 UNIQUE(application_id,revision), FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision),
 CHECK((action='DISAPPROVE' AND remarks IS NOT NULL AND btrim(remarks)<>'' AND days_with_pay IS NULL AND days_without_pay IS NULL AND other_particulars IS NULL)
 OR (action='APPROVE' AND days_with_pay IS NOT NULL AND days_without_pay IS NOT NULL
 AND days_with_pay BETWEEN 0 AND 366 AND days_without_pay BETWEEN 0 AND 366))
);
ALTER TABLE leave_application_events ADD COLUMN authority_decision_id UUID REFERENCES leave_authority_decisions(id);
CREATE INDEX leave_authority_challenge_application ON leave_authority_challenges(application_id);
CREATE INDEX leave_pending_authority ON leave_applications(submitted_at,id) WHERE status='PENDING_APPROVING_AUTHORITY';
CREATE OR REPLACE FUNCTION guard_leave_application() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='INSERT' THEN
  IF NEW.status<>'DRAFT' OR NEW.revision<>0 THEN RAISE EXCEPTION 'Applications must begin as drafts' USING ERRCODE='23514'; END IF;
  RETURN NEW;
 END IF;
 IF TG_OP='DELETE' THEN
  IF OLD.status<>'DRAFT' THEN RAISE EXCEPTION 'Submission history cannot be deleted' USING ERRCODE='23514'; END IF;
  RETURN OLD;
 END IF;
 IF ROW(NEW.id,NEW.employee_id,NEW.created_by,NEW.reference,NEW.created_at) IS DISTINCT FROM
 ROW(OLD.id,OLD.employee_id,OLD.created_by,OLD.reference,OLD.created_at) THEN
  RAISE EXCEPTION 'Application identity is immutable' USING ERRCODE='23514';
 END IF;
 IF OLD.status='PENDING_DEPARTMENT_HEAD' THEN
  IF NEW.status NOT IN ('RETURNED_FOR_CORRECTION','PENDING_APPROVING_AUTHORITY') OR
   (to_jsonb(NEW)-ARRAY['status','version','updated_at']) IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['status','version','updated_at']) THEN
   RAISE EXCEPTION 'Only a signed Department Head transition is allowed' USING ERRCODE='23514';
  END IF;
 ELSIF OLD.status='PENDING_APPROVING_AUTHORITY' THEN
  IF NEW.status NOT IN ('PENDING_HR_CERTIFICATION','DISAPPROVED') OR
   (to_jsonb(NEW)-ARRAY['status','version','updated_at']) IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['status','version','updated_at']) THEN
   RAISE EXCEPTION 'Only a signed approving-authority transition is allowed' USING ERRCODE='23514'; END IF;
 ELSIF OLD.status IN ('PENDING_HR_CERTIFICATION','DISAPPROVED') THEN
  RAISE EXCEPTION 'Final decisions cannot be edited in this milestone' USING ERRCODE='23514';
 ELSIF OLD.status='RETURNED_FOR_CORRECTION' THEN
  IF NEW.status='PENDING_DEPARTMENT_HEAD' THEN
   IF NEW.revision<>OLD.revision+1 THEN RAISE EXCEPTION 'Resubmission requires a new revision' USING ERRCODE='23514'; END IF;
  ELSIF NEW.status='RETURNED_FOR_CORRECTION' THEN
   IF (to_jsonb(NEW)-ARRAY['leave_type_id','start_date','end_date','detail_kind','location','illness','remarks','commutation','partial_date','partial_fraction','version','updated_at'])
    IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['leave_type_id','start_date','end_date','detail_kind','location','illness','remarks','commutation','partial_date','partial_fraction','version','updated_at']) THEN
    RAISE EXCEPTION 'Only applicant correction fields are editable' USING ERRCODE='23514'; END IF;
  ELSE RAISE EXCEPTION 'Invalid correction transition' USING ERRCODE='23514'; END IF;
 ELSIF NEW.status NOT IN ('DRAFT','PENDING_DEPARTMENT_HEAD') OR NEW.revision<>0 THEN
  RAISE EXCEPTION 'Invalid draft transition' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE OR REPLACE FUNCTION require_submitted_leave_child() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE app leave_applications%ROWTYPE;
BEGIN
 SELECT * INTO app FROM leave_applications WHERE id=NEW.application_id;
 IF NOT EXISTS(SELECT 1 FROM leave_submission_revisions WHERE application_id=NEW.application_id AND revision=NEW.revision) THEN
  RAISE EXCEPTION 'Artifacts require a preserved submission revision' USING ERRCODE='23514';
 END IF;
 IF NEW.revision<>app.revision THEN RAISE EXCEPTION 'Cannot append to a superseded submission' USING ERRCODE='23514'; END IF;
 IF TG_TABLE_NAME='leave_application_routes' THEN
  IF NOT EXISTS(SELECT 1 FROM signing_authorities a WHERE a.id=NEW.authority_assignment_id AND a.user_id=NEW.approver_id
   AND a.authority_type=NEW.authority_type AND (a.department_id=NEW.department_id OR (a.department_id IS NULL AND NEW.stage IN ('APPROVING_AUTHORITY','HR_CERTIFICATION'))))
   OR (NEW.stage='APPROVING_AUTHORITY' AND app.status<>'PENDING_APPROVING_AUTHORITY')
   OR (NEW.stage='HR_CERTIFICATION' AND app.status<>'PENDING_HR_CERTIFICATION') THEN
   RAISE EXCEPTION 'Route must match its assignment and workflow stage' USING ERRCODE='23514'; END IF;
 ELSIF TG_TABLE_NAME='leave_application_events' THEN
  IF (NEW.action IN ('APPROVING_AUTHORITY_APPROVED','APPROVING_AUTHORITY_DISAPPROVED','ROUTED_TO_HR_CERTIFIER')) <> (NEW.authority_decision_id IS NOT NULL) THEN
   RAISE EXCEPTION 'Decision events require decision evidence exclusively' USING ERRCODE='23514'; END IF;
  IF NEW.authority_decision_id IS NOT NULL AND NOT EXISTS(
   SELECT 1 FROM leave_authority_decisions d WHERE d.id=NEW.authority_decision_id AND d.application_id=NEW.application_id
   AND d.revision=NEW.revision AND d.actor_id=NEW.actor_id AND d.signed_at=NEW.occurred_at
   AND (NEW.action='ROUTED_TO_HR_CERTIFIER' OR d.remarks IS NOT DISTINCT FROM NEW.remarks)) THEN
   RAISE EXCEPTION 'Event decision evidence does not match' USING ERRCODE='23514'; END IF;
  IF NEW.route_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM leave_application_routes r WHERE r.id=NEW.route_id AND r.application_id=NEW.application_id AND r.revision=NEW.revision AND r.stage=NEW.stage) THEN
   RAISE EXCEPTION 'Event route belongs to a different submission or stage' USING ERRCODE='23514'; END IF;
  IF NEW.applicant_signature_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM leave_applicant_signatures s WHERE s.id=NEW.applicant_signature_id AND s.application_id=NEW.application_id AND s.revision=NEW.revision AND s.signer_id=NEW.actor_id) THEN
   RAISE EXCEPTION 'Event applicant signature does not match' USING ERRCODE='23514'; END IF;
  IF NEW.head_action_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM leave_head_actions h WHERE h.id=NEW.head_action_id AND h.application_id=NEW.application_id AND h.revision=NEW.revision AND h.actor_id=NEW.actor_id AND h.signed_at=NEW.occurred_at
   AND (NEW.action='ROUTED_TO_APPROVING_AUTHORITY' OR h.remarks IS NOT DISTINCT FROM NEW.remarks)) THEN
   RAISE EXCEPTION 'Event signed action does not match' USING ERRCODE='23514'; END IF;
 END IF;
 RETURN NULL;
END $$;
CREATE OR REPLACE FUNCTION verify_leave_submission() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE app leave_applications%ROWTYPE; decision leave_head_actions%ROWTYPE;
BEGIN
 SELECT * INTO app FROM leave_applications WHERE id=NEW.id;
 IF app.status='DRAFT' THEN RETURN NULL; END IF;
 IF NOT EXISTS(SELECT 1 FROM leave_applicant_signatures s JOIN leave_signing_challenges c ON c.id=s.challenge_id
  JOIN user_accounts u ON u.id=s.signer_id WHERE s.application_id=app.id AND s.revision=app.revision AND c.application_id=app.id
  AND c.actor_id=s.signer_id AND u.employee_id=app.employee_id AND s.signed_at=app.submitted_at)
 OR NOT EXISTS(SELECT 1 FROM leave_application_routes r WHERE r.application_id=app.id AND r.revision=app.revision
  AND r.stage='DEPARTMENT_HEAD' AND r.department_id=app.department_id_snapshot)
 OR (SELECT count(*) FROM leave_application_events e WHERE e.application_id=app.id AND e.revision=app.revision
  AND e.action IN ('SUBMITTED','EMPLOYEE_RESUBMITTED','ROUTED_TO_DEPARTMENT_HEAD'))<>2 THEN
  RAISE EXCEPTION 'Submission requires signature, route and history' USING ERRCODE='23514';
 END IF;
 SELECT * INTO decision FROM leave_head_actions WHERE application_id=app.id AND revision=app.revision;
 IF app.status='PENDING_DEPARTMENT_HEAD' AND decision.id IS NOT NULL THEN
  RAISE EXCEPTION 'Signed action requires a transition' USING ERRCODE='23514';
 END IF;
 IF app.status IN ('RETURNED_FOR_CORRECTION','PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','DISAPPROVED') THEN
  IF decision.id IS NULL OR (app.status='RETURNED_FOR_CORRECTION')<>(decision.action='RETURN_FOR_CORRECTION')
   OR NOT EXISTS(SELECT 1 FROM leave_application_routes r JOIN leave_head_challenges c ON c.id=decision.challenge_id
    WHERE r.id=decision.route_id AND r.application_id=app.id AND r.revision=app.revision AND r.stage='DEPARTMENT_HEAD'
    AND r.approver_id=decision.actor_id AND c.actor_id=decision.actor_id AND c.application_id=app.id
    AND c.revision=app.revision AND c.action=decision.action AND c.remarks IS NOT DISTINCT FROM decision.remarks
    AND decision.signed_at>=c.created_at AND decision.signed_at<c.expires_at)
   OR NOT EXISTS(SELECT 1 FROM leave_application_events e WHERE e.head_action_id=decision.id AND e.application_id=app.id
    AND e.actor_id=decision.actor_id AND e.revision=app.revision AND e.action=CASE decision.action
     WHEN 'FOR_APPROVAL' THEN 'DEPARTMENT_HEAD_RECOMMENDED' WHEN 'FOR_DISAPPROVAL' THEN 'DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL'
     ELSE 'DEPARTMENT_HEAD_RETURNED' END) THEN
   RAISE EXCEPTION 'Transition requires routed signed action and history' USING ERRCODE='23514';
  END IF;
 END IF;
 IF app.status IN ('PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','DISAPPROVED') AND NOT EXISTS(
  SELECT 1 FROM leave_application_routes r JOIN leave_application_events e ON e.route_id=r.id
  WHERE r.application_id=app.id AND r.revision=app.revision AND r.stage='APPROVING_AUTHORITY'
  AND e.application_id=app.id AND e.revision=app.revision AND e.action='ROUTED_TO_APPROVING_AUTHORITY'
  AND e.head_action_id=decision.id) THEN
  RAISE EXCEPTION 'Recommendation requires approving authority routing' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;

CREATE FUNCTION verify_authority_decision_state() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE app leave_applications%ROWTYPE; d leave_authority_decisions%ROWTYPE; app_id UUID;
BEGIN
 IF TG_TABLE_NAME='leave_applications' THEN app_id=NEW.id; ELSE app_id=NEW.application_id; END IF;
 SELECT * INTO app FROM leave_applications WHERE id=app_id;
 SELECT * INTO d FROM leave_authority_decisions WHERE application_id=app_id AND revision=app.revision;
 IF app.status NOT IN ('PENDING_HR_CERTIFICATION','DISAPPROVED') THEN
  IF d.id IS NOT NULL THEN RAISE EXCEPTION 'Decision requires completed transition' USING ERRCODE='23514'; END IF;
  RETURN NULL;
 END IF;
 IF d.id IS NULL OR (app.status='DISAPPROVED')<>(d.action='DISAPPROVE') THEN
  RAISE EXCEPTION 'Final state requires matching decision' USING ERRCODE='23514'; END IF;
 IF NOT EXISTS(
  SELECT 1 FROM leave_authority_challenges c JOIN leave_application_routes r ON r.id=d.route_id
  JOIN leave_head_actions h ON h.id=d.head_action_id
  WHERE c.id=d.challenge_id AND c.application_id=app_id AND c.revision=app.revision AND c.actor_id=d.actor_id
  AND app.version=c.application_version+1 AND c.action=d.action
  AND ROW(c.remarks,c.days_with_pay,c.days_without_pay,c.other_particulars) IS NOT DISTINCT FROM
      ROW(d.remarks,d.days_with_pay,d.days_without_pay,d.other_particulars)
  AND d.signed_at>=c.created_at AND d.signed_at<c.expires_at
  AND r.application_id=app_id AND r.revision=app.revision AND r.stage='APPROVING_AUTHORITY'
  AND r.approver_id=d.actor_id AND r.authority_type=d.authority_type
  AND h.application_id=app_id AND h.revision=app.revision AND h.action IN ('FOR_APPROVAL','FOR_DISAPPROVAL')) THEN
  RAISE EXCEPTION 'Decision evidence does not match routed revision and signed intent' USING ERRCODE='23514'; END IF;
 IF d.action='APPROVE' AND d.days_with_pay+d.days_without_pay<>app.working_days THEN
  RAISE EXCEPTION 'Approval day allocation must match submitted working days' USING ERRCODE='23514'; END IF;
 IF NOT EXISTS(SELECT 1 FROM leave_application_events e WHERE e.application_id=app_id AND e.revision=app.revision
  AND e.authority_decision_id=d.id AND e.route_id=d.route_id AND e.actor_id=d.actor_id AND e.stage='APPROVING_AUTHORITY'
  AND e.action=CASE d.action WHEN 'APPROVE' THEN 'APPROVING_AUTHORITY_APPROVED' ELSE 'APPROVING_AUTHORITY_DISAPPROVED' END) THEN
  RAISE EXCEPTION 'Decision requires immutable workflow event' USING ERRCODE='23514'; END IF;
 IF d.action='APPROVE' THEN
  IF NOT EXISTS(SELECT 1 FROM leave_application_routes r JOIN leave_application_events e ON e.route_id=r.id
   WHERE r.application_id=app_id AND r.revision=app.revision AND r.stage='HR_CERTIFICATION'
   AND e.application_id=app_id AND e.revision=app.revision AND e.authority_decision_id=d.id
   AND e.action='ROUTED_TO_HR_CERTIFIER' AND e.actor_id=d.actor_id) THEN
   RAISE EXCEPTION 'Approval requires HR routing and history' USING ERRCODE='23514'; END IF;
 ELSIF EXISTS(SELECT 1 FROM leave_application_routes r WHERE r.application_id=app_id AND r.revision=app.revision AND r.stage='HR_CERTIFICATION') THEN
  RAISE EXCEPTION 'Disapproval cannot route to HR' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER authority_transition_complete AFTER UPDATE ON leave_applications
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_authority_decision_state();
CREATE CONSTRAINT TRIGGER authority_evidence_complete AFTER INSERT ON leave_authority_decisions
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_authority_decision_state();
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON leave_authority_challenges FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON leave_authority_challenges FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON leave_authority_decisions FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER no_truncate BEFORE TRUNCATE ON leave_authority_decisions FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

