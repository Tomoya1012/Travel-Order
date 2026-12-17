-- F06: preserve existing revisions and restore missing serialization rows on upgrade.
INSERT INTO signing_authority_guard(id,revision) VALUES(1,0) ON CONFLICT(id) DO NOTHING;
INSERT INTO employee_schedule_guard(id,revision) VALUES(1,0) ON CONFLICT(id) DO NOTHING;
INSERT INTO leave_account_posting_guards(leave_account_id) SELECT id FROM leave_accounts ON CONFLICT(leave_account_id) DO NOTHING;
DO $$ DECLARE t TEXT; BEGIN
 FOREACH t IN ARRAY ARRAY['signing_authority_guard','employee_schedule_guard','leave_account_posting_guards'] LOOP
  EXECUTE format('CREATE TRIGGER serialization_guard_no_delete BEFORE DELETE ON %I FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation()',t);
  EXECUTE format('CREATE TRIGGER serialization_guard_no_truncate BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation()',t);
 END LOOP;
END $$;

CREATE OR REPLACE FUNCTION validate_signing_authority_scope() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.effective_to < NEW.effective_from THEN RETURN NEW; END IF;
 UPDATE signing_authority_guard SET revision=revision+1 WHERE id=1;
 IF NOT FOUND THEN RAISE EXCEPTION 'Signing authority serialization guard missing' USING ERRCODE='23514'; END IF;
 IF NEW.active AND EXISTS (
  SELECT 1 FROM signing_authorities a WHERE a.id<>NEW.id AND a.active
   AND a.authority_type=NEW.authority_type AND a.department_id IS NOT DISTINCT FROM NEW.department_id
   AND daterange(a.effective_from,a.effective_to,'[]') && daterange(NEW.effective_from,NEW.effective_to,'[]')) THEN
  RAISE EXCEPTION 'Overlapping authority assignment for this scope' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION validate_employee_schedule() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='UPDATE' AND (NEW.employee_id,NEW.schedule_id,NEW.effective_from) IS DISTINCT FROM (OLD.employee_id,OLD.schedule_id,OLD.effective_from) THEN
  RAISE EXCEPTION 'Keep assignment identity and start date; end-date it and add a new assignment' USING ERRCODE='23514';
 END IF;
 PERFORM 1 FROM work_schedules WHERE id=NEW.schedule_id FOR UPDATE;
 UPDATE employee_schedule_guard SET revision=revision+1 WHERE id=1;
 IF NOT FOUND THEN RAISE EXCEPTION 'Employee schedule serialization guard missing' USING ERRCODE='23514'; END IF;
 IF NEW.effective_to < NEW.effective_from THEN RETURN NEW; END IF;
 IF NEW.active AND EXISTS (SELECT 1 FROM employee_schedule_assignments a
  WHERE a.id<>NEW.id AND a.employee_id=NEW.employee_id AND a.active
   AND daterange(a.effective_from,a.effective_to,'[]') && daterange(NEW.effective_from,NEW.effective_to,'[]')) THEN
  RAISE EXCEPTION 'Overlapping employee schedule assignment' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;

-- F05: validate new appends only; never rewrite historical event/evidence rows.
-- See docs/INTEGRITY_F05_F06_F04.md for the complete action/evidence matrix.
CREATE FUNCTION validate_workflow_event_append() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE a leave_applications%ROWTYPE; r leave_application_routes%ROWTYPE;
 s leave_applicant_signatures%ROWTYPE; h leave_head_actions%ROWTYPE;
 d leave_authority_decisions%ROWTYPE; c leave_hr_certifications%ROWTYPE;
 expected_action TEXT;
BEGIN
 -- Per-application locking also prevents a child append racing a terminal transition.
 SELECT * INTO a FROM leave_applications WHERE id=NEW.application_id FOR UPDATE;
 IF NOT FOUND OR NEW.revision<>a.revision OR a.status IN ('DRAFT','RETURNED_FOR_CORRECTION','DISAPPROVED','FINALIZED') THEN
  RAISE EXCEPTION 'Workflow event cannot be appended in this application state or revision' USING ERRCODE='23514';
 END IF;
 IF NEW.route_id IS NULL OR num_nonnulls(NEW.applicant_signature_id,NEW.head_action_id,NEW.authority_decision_id,NEW.hr_certification_id)<>1 THEN
  RAISE EXCEPTION 'Workflow event requires a route and exactly one action-specific evidence reference' USING ERRCODE='23514';
 END IF;
 SELECT * INTO r FROM leave_application_routes WHERE id=NEW.route_id;
 IF NOT FOUND OR r.application_id<>NEW.application_id OR r.revision<>NEW.revision OR r.stage<>NEW.stage THEN
  RAISE EXCEPTION 'Workflow event route does not match application, revision and stage' USING ERRCODE='23514';
 END IF;
 IF NEW.action IN ('SUBMITTED','EMPLOYEE_RESUBMITTED','ROUTED_TO_DEPARTMENT_HEAD') THEN
  SELECT * INTO s FROM leave_applicant_signatures WHERE id=NEW.applicant_signature_id;
  IF NOT FOUND OR a.status<>'PENDING_DEPARTMENT_HEAD' OR NEW.stage<>'DEPARTMENT_HEAD'
   OR s.application_id<>NEW.application_id OR s.revision<>NEW.revision OR s.signer_id<>NEW.actor_id
   OR s.signer_id<>a.created_by OR s.signed_at<>NEW.occurred_at OR s.signed_at<>a.submitted_at
   OR r.routed_at<>NEW.occurred_at OR NEW.remarks IS NOT NULL
   OR (NEW.action='SUBMITTED' AND NEW.revision<>0) OR (NEW.action='EMPLOYEE_RESUBMITTED' AND NEW.revision=0) THEN
   RAISE EXCEPTION 'Workflow event applicant evidence does not match action and submission' USING ERRCODE='23514';
  END IF;
 ELSIF NEW.action IN ('DEPARTMENT_HEAD_RECOMMENDED','DEPARTMENT_HEAD_RETURNED','DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL','ROUTED_TO_APPROVING_AUTHORITY') THEN
  SELECT * INTO h FROM leave_head_actions WHERE id=NEW.head_action_id;
  IF NOT FOUND OR a.status<>'PENDING_DEPARTMENT_HEAD' OR h.application_id<>NEW.application_id
   OR h.revision<>NEW.revision OR h.actor_id<>NEW.actor_id OR h.signed_at<>NEW.occurred_at THEN
   RAISE EXCEPTION 'Workflow event Department Head evidence does not match' USING ERRCODE='23514';
  END IF;
  IF NEW.action='ROUTED_TO_APPROVING_AUTHORITY' THEN
   IF h.action NOT IN ('FOR_APPROVAL','FOR_DISAPPROVAL') OR NEW.stage<>'APPROVING_AUTHORITY'
    OR r.routed_at<>NEW.occurred_at OR NEW.remarks IS NOT NULL THEN
    RAISE EXCEPTION 'Workflow routing event requires a recommendation' USING ERRCODE='23514'; END IF;
  ELSE
   expected_action=CASE h.action WHEN 'FOR_APPROVAL' THEN 'DEPARTMENT_HEAD_RECOMMENDED'
    WHEN 'FOR_DISAPPROVAL' THEN 'DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL' ELSE 'DEPARTMENT_HEAD_RETURNED' END;
   IF NEW.action<>expected_action OR NEW.stage<>'DEPARTMENT_HEAD' OR NEW.route_id<>h.route_id
    OR r.approver_id<>NEW.actor_id OR NEW.remarks IS DISTINCT FROM h.remarks THEN
    RAISE EXCEPTION 'Workflow event action does not match Department Head evidence' USING ERRCODE='23514'; END IF;
  END IF;
 ELSIF NEW.action IN ('APPROVING_AUTHORITY_APPROVED','APPROVING_AUTHORITY_DISAPPROVED','ROUTED_TO_HR_CERTIFIER') THEN
  SELECT * INTO d FROM leave_authority_decisions WHERE id=NEW.authority_decision_id;
  IF NOT FOUND OR a.status<>'PENDING_APPROVING_AUTHORITY' OR d.application_id<>NEW.application_id
   OR d.revision<>NEW.revision OR d.actor_id<>NEW.actor_id OR d.signed_at<>NEW.occurred_at THEN
   RAISE EXCEPTION 'Workflow event approving-authority evidence does not match' USING ERRCODE='23514'; END IF;
  IF NEW.action='ROUTED_TO_HR_CERTIFIER' THEN
   IF d.action<>'APPROVE' OR NEW.stage<>'HR_CERTIFICATION' OR r.routed_at<>NEW.occurred_at OR NEW.remarks IS NOT NULL THEN
    RAISE EXCEPTION 'Workflow HR routing event requires approval' USING ERRCODE='23514'; END IF;
  ELSE
   expected_action=CASE d.action WHEN 'APPROVE' THEN 'APPROVING_AUTHORITY_APPROVED' ELSE 'APPROVING_AUTHORITY_DISAPPROVED' END;
   IF NEW.action<>expected_action OR NEW.stage<>'APPROVING_AUTHORITY' OR NEW.route_id<>d.route_id
    OR r.approver_id<>NEW.actor_id OR NEW.remarks IS DISTINCT FROM d.remarks THEN
    RAISE EXCEPTION 'Workflow event action does not match approving-authority evidence' USING ERRCODE='23514'; END IF;
  END IF;
 ELSIF NEW.action='HR_CERTIFIED_FINALIZED' THEN
  SELECT * INTO c FROM leave_hr_certifications WHERE id=NEW.hr_certification_id;
  IF NOT FOUND OR a.status<>'PENDING_HR_CERTIFICATION' OR c.application_id<>NEW.application_id
   OR c.revision<>NEW.revision OR c.actor_id<>NEW.actor_id OR c.signed_at<>NEW.occurred_at
   OR NEW.stage<>'HR_CERTIFICATION' OR NEW.route_id<>c.route_id OR r.approver_id<>NEW.actor_id OR NEW.remarks IS NOT NULL THEN
   RAISE EXCEPTION 'Workflow event HR certification evidence does not match' USING ERRCODE='23514'; END IF;
 ELSE
  RAISE EXCEPTION 'Unsupported workflow event action' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER workflow_event_append_valid BEFORE INSERT ON leave_application_events
 FOR EACH ROW EXECUTE FUNCTION validate_workflow_event_append();

-- A child-only append must not evade the parent transition validators. The before
-- and deferred state checks require the corresponding transition in this transaction.
CREATE FUNCTION verify_workflow_event_transition() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE expected_state TEXT;
BEGIN
 expected_state=CASE
  WHEN NEW.action IN ('SUBMITTED','EMPLOYEE_RESUBMITTED','ROUTED_TO_DEPARTMENT_HEAD') THEN 'PENDING_DEPARTMENT_HEAD'
  WHEN NEW.action='DEPARTMENT_HEAD_RETURNED' THEN 'RETURNED_FOR_CORRECTION'
  WHEN NEW.action IN ('DEPARTMENT_HEAD_RECOMMENDED','DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL','ROUTED_TO_APPROVING_AUTHORITY') THEN 'PENDING_APPROVING_AUTHORITY'
  WHEN NEW.action IN ('APPROVING_AUTHORITY_APPROVED','ROUTED_TO_HR_CERTIFIER') THEN 'PENDING_HR_CERTIFICATION'
  WHEN NEW.action='APPROVING_AUTHORITY_DISAPPROVED' THEN 'DISAPPROVED'
  WHEN NEW.action='HR_CERTIFIED_FINALIZED' THEN 'FINALIZED' END;
 IF expected_state IS NULL OR NOT EXISTS(SELECT 1 FROM leave_applications a
  WHERE a.id=NEW.application_id AND a.revision=NEW.revision AND a.status=expected_state) THEN
  RAISE EXCEPTION 'Workflow event requires its completed application transition' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER workflow_event_transition_complete AFTER INSERT ON leave_application_events
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_workflow_event_transition();
