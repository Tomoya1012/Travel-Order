-- V11 submission artifacts remain immutable. Each corrected submission adds a revision.
ALTER TABLE leave_applications ADD COLUMN revision INTEGER NOT NULL DEFAULT 0 CHECK(revision>=0);
ALTER TABLE leave_applications DROP CONSTRAINT leave_applications_status_check;
ALTER TABLE leave_applications ADD CHECK(status IN ('DRAFT','PENDING_DEPARTMENT_HEAD','RETURNED_FOR_CORRECTION','PENDING_APPROVING_AUTHORITY'));
-- Locate the V11 completeness check by its expression, independent of generated numbering.
DO $$ DECLARE c RECORD; BEGIN
 FOR c IN SELECT conname FROM pg_constraint WHERE conrelid='leave_applications'::regclass
 AND contype='c' AND pg_get_constraintdef(oid) LIKE '%submitted_at IS NOT NULL%'
 LOOP EXECUTE format('ALTER TABLE leave_applications DROP CONSTRAINT %I',c.conname); END LOOP;
END $$;
ALTER TABLE leave_applications ADD CHECK(status IN ('DRAFT','RETURNED_FOR_CORRECTION') OR
 (submitted_at IS NOT NULL AND filing_date IS NOT NULL AND leave_type_id IS NOT NULL
 AND start_date IS NOT NULL AND end_date IS NOT NULL AND detail_kind IS NOT NULL AND commutation IS NOT NULL
 AND working_days>0 AND working_days IS NOT NULL AND estimated_charge>0 AND estimated_charge IS NOT NULL
 AND calculation_snapshot IS NOT NULL AND clearance_id IS NOT NULL AND employee_no_snapshot IS NOT NULL
 AND first_name_snapshot IS NOT NULL AND last_name_snapshot IS NOT NULL AND department_id_snapshot IS NOT NULL
 AND department_snapshot IS NOT NULL AND position_snapshot IS NOT NULL AND salary_snapshot IS NOT NULL
 AND leave_code_snapshot IS NOT NULL AND leave_name_snapshot IS NOT NULL));

ALTER TABLE leave_applicant_signatures DROP CONSTRAINT leave_applicant_signatures_application_id_key;
ALTER TABLE leave_applicant_signatures ADD COLUMN revision INTEGER NOT NULL DEFAULT 0;
ALTER TABLE leave_applicant_signatures ADD UNIQUE(application_id,revision);
ALTER TABLE leave_application_routes DROP CONSTRAINT leave_application_routes_application_id_key;
ALTER TABLE leave_application_routes DROP CONSTRAINT leave_application_routes_stage_check;
ALTER TABLE leave_application_routes ADD COLUMN revision INTEGER NOT NULL DEFAULT 0;
ALTER TABLE leave_application_routes ADD COLUMN authority_type VARCHAR(30) NOT NULL DEFAULT 'DEPARTMENT_HEAD'
 CHECK(authority_type IN ('DEPARTMENT_HEAD','MAYOR','VICE_MAYOR'));
ALTER TABLE leave_application_routes ADD CHECK((stage='DEPARTMENT_HEAD' AND authority_type='DEPARTMENT_HEAD') OR
 (stage='APPROVING_AUTHORITY' AND authority_type IN ('MAYOR','VICE_MAYOR')));
ALTER TABLE leave_application_routes ADD UNIQUE(application_id,revision,stage);
ALTER TABLE leave_application_events DROP CONSTRAINT leave_application_events_application_id_action_key;
ALTER TABLE leave_application_events DROP CONSTRAINT leave_application_events_action_check;
ALTER TABLE leave_application_events DROP CONSTRAINT leave_application_events_stage_check;
ALTER TABLE leave_application_events ADD COLUMN revision INTEGER NOT NULL DEFAULT 0;
ALTER TABLE leave_application_events ADD COLUMN remarks VARCHAR(1000);
ALTER TABLE leave_application_events ADD COLUMN route_id UUID REFERENCES leave_application_routes(id);
ALTER TABLE leave_application_events ADD COLUMN applicant_signature_id UUID REFERENCES leave_applicant_signatures(id);
ALTER TABLE leave_application_events ADD CHECK(action IN ('SUBMITTED','EMPLOYEE_RESUBMITTED','ROUTED_TO_DEPARTMENT_HEAD',
 'DEPARTMENT_HEAD_RECOMMENDED','DEPARTMENT_HEAD_RETURNED','DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL','ROUTED_TO_APPROVING_AUTHORITY'));
ALTER TABLE leave_application_events ADD CHECK(stage IN ('DEPARTMENT_HEAD','APPROVING_AUTHORITY'));
ALTER TABLE leave_application_events ADD UNIQUE(application_id,revision,action);

CREATE TABLE leave_submission_revisions (
 application_id UUID NOT NULL REFERENCES leave_applications(id), revision INTEGER NOT NULL CHECK(revision>=0),
 facts JSONB NOT NULL, PRIMARY KEY(application_id,revision)
);
INSERT INTO leave_submission_revisions SELECT id,revision,to_jsonb(a) FROM leave_applications a WHERE status<>'DRAFT';
ALTER TABLE leave_applicant_signatures ADD FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision);
ALTER TABLE leave_application_routes ADD FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision);
ALTER TABLE leave_application_events ADD FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision);
CREATE TABLE leave_head_challenges (
 id UUID PRIMARY KEY, application_id UUID NOT NULL REFERENCES leave_applications(id),
 revision INTEGER NOT NULL, application_version BIGINT NOT NULL, actor_id UUID NOT NULL REFERENCES user_accounts(id),
 credentials_version BIGINT NOT NULL, action VARCHAR(40) NOT NULL CHECK(action IN ('FOR_APPROVAL','FOR_DISAPPROVAL','RETURN_FOR_CORRECTION')),
 remarks VARCHAR(1000), created_at TIMESTAMPTZ NOT NULL, expires_at TIMESTAMPTZ NOT NULL CHECK(expires_at>created_at),
 CHECK(action='FOR_APPROVAL' OR (remarks IS NOT NULL AND btrim(remarks)<>'')),
 FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision)
);
CREATE TABLE leave_head_actions (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), application_id UUID NOT NULL REFERENCES leave_applications(id),
 revision INTEGER NOT NULL, challenge_id UUID NOT NULL UNIQUE REFERENCES leave_head_challenges(id),
 route_id UUID NOT NULL REFERENCES leave_application_routes(id), actor_id UUID NOT NULL REFERENCES user_accounts(id),
 action VARCHAR(40) NOT NULL CHECK(action IN ('FOR_APPROVAL','FOR_DISAPPROVAL','RETURN_FOR_CORRECTION')),
 stage VARCHAR(40) NOT NULL DEFAULT 'DEPARTMENT_HEAD' CHECK(stage='DEPARTMENT_HEAD'),
 remarks VARCHAR(1000), signed_at TIMESTAMPTZ NOT NULL,
 png BYTEA NOT NULL CHECK(octet_length(png) BETWEEN 50 AND 102400),
 sha256 VARCHAR(64) NOT NULL CHECK(sha256=encode(sha256(png),'hex')),
 width INT NOT NULL CHECK(width=600), height INT NOT NULL CHECK(height=200),
 UNIQUE(application_id,revision), FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision),
 CHECK(action='FOR_APPROVAL' OR (remarks IS NOT NULL AND btrim(remarks)<>''))
);
ALTER TABLE leave_application_events ADD COLUMN head_action_id UUID REFERENCES leave_head_actions(id);
CREATE INDEX leave_head_challenge_application ON leave_head_challenges(application_id);
CREATE INDEX leave_pending_heads ON leave_applications(status,submitted_at) WHERE status='PENDING_DEPARTMENT_HEAD';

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
  RAISE EXCEPTION 'Approving authority decisions are not implemented' USING ERRCODE='23514';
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

CREATE FUNCTION capture_leave_revision() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.status='PENDING_DEPARTMENT_HEAD' AND OLD.status IN ('DRAFT','RETURNED_FOR_CORRECTION') THEN
  INSERT INTO leave_submission_revisions VALUES(NEW.id,NEW.revision,to_jsonb(NEW));
 END IF; RETURN NULL;
END $$;
CREATE TRIGGER capture_leave_revision AFTER UPDATE ON leave_applications FOR EACH ROW EXECUTE FUNCTION capture_leave_revision();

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
   AND a.authority_type=NEW.authority_type AND (a.department_id=NEW.department_id OR (a.department_id IS NULL AND NEW.stage='APPROVING_AUTHORITY')))
   OR (NEW.stage='APPROVING_AUTHORITY' AND app.status<>'PENDING_APPROVING_AUTHORITY') THEN
   RAISE EXCEPTION 'Route must match its assignment and workflow stage' USING ERRCODE='23514'; END IF;
 ELSIF TG_TABLE_NAME='leave_application_events' THEN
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
 IF app.status IN ('RETURNED_FOR_CORRECTION','PENDING_APPROVING_AUTHORITY') THEN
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
 IF app.status='PENDING_APPROVING_AUTHORITY' AND NOT EXISTS(
  SELECT 1 FROM leave_application_routes r JOIN leave_application_events e ON e.route_id=r.id
  WHERE r.application_id=app.id AND r.revision=app.revision AND r.stage='APPROVING_AUTHORITY'
  AND e.application_id=app.id AND e.revision=app.revision AND e.action='ROUTED_TO_APPROVING_AUTHORITY'
  AND e.head_action_id=decision.id) THEN
  RAISE EXCEPTION 'Recommendation requires approving authority routing' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;

CREATE FUNCTION verify_head_action_completion() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM leave_applications a JOIN leave_head_challenges c ON c.id=NEW.challenge_id
  JOIN leave_application_routes r ON r.id=NEW.route_id
  WHERE a.id=NEW.application_id AND a.revision=NEW.revision
  AND a.status=CASE WHEN NEW.action='RETURN_FOR_CORRECTION' THEN 'RETURNED_FOR_CORRECTION' ELSE 'PENDING_APPROVING_AUTHORITY' END
  AND a.version=c.application_version+1
  AND c.application_id=a.id AND c.revision=a.revision AND c.actor_id=NEW.actor_id AND c.action=NEW.action
  AND c.remarks IS NOT DISTINCT FROM NEW.remarks AND c.created_at<=NEW.signed_at AND c.expires_at>NEW.signed_at
  AND r.application_id=a.id AND r.revision=a.revision AND r.stage='DEPARTMENT_HEAD' AND r.approver_id=NEW.actor_id) THEN
  RAISE EXCEPTION 'Signed action must complete its routed transition' USING ERRCODE='23514'; END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER head_action_complete AFTER INSERT ON leave_head_actions
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_head_action_completion();

CREATE FUNCTION verify_revision_capture() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM leave_applications a WHERE a.id=NEW.application_id AND a.revision=NEW.revision
  AND a.status='PENDING_DEPARTMENT_HEAD' AND NEW.facts=to_jsonb(a)) THEN
  RAISE EXCEPTION 'Revision must capture the complete submitted application' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER revision_capture_valid BEFORE INSERT ON leave_submission_revisions FOR EACH ROW EXECUTE FUNCTION verify_revision_capture();

-- Every new evidence table has the same append-only safeguards as V11 history.
DO $$ DECLARE t TEXT; BEGIN
 FOREACH t IN ARRAY ARRAY['leave_submission_revisions','leave_head_challenges','leave_head_actions'] LOOP
  EXECUTE format('CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation()',t);
  EXECUTE format('CREATE TRIGGER no_truncate BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation()',t);
 END LOOP;
END $$;
