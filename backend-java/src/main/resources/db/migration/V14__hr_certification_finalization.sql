-- HR certification only. Earlier migration bytes and submitted evidence remain unchanged.
ALTER TABLE leave_applications DROP CONSTRAINT leave_applications_status_check;
ALTER TABLE leave_applications ADD CONSTRAINT leave_applications_status_check CHECK(status IN
 ('DRAFT','PENDING_DEPARTMENT_HEAD','RETURNED_FOR_CORRECTION','PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','DISAPPROVED','FINALIZED'));
ALTER TABLE leave_application_events DROP CONSTRAINT leave_application_events_action_check;
ALTER TABLE leave_application_events ADD CONSTRAINT leave_application_events_action_check CHECK(action IN
 ('SUBMITTED','EMPLOYEE_RESUBMITTED','ROUTED_TO_DEPARTMENT_HEAD','DEPARTMENT_HEAD_RECOMMENDED','DEPARTMENT_HEAD_RETURNED',
  'DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL','ROUTED_TO_APPROVING_AUTHORITY','APPROVING_AUTHORITY_APPROVED',
  'APPROVING_AUTHORITY_DISAPPROVED','ROUTED_TO_HR_CERTIFIER','HR_CERTIFIED_FINALIZED'));

CREATE TABLE leave_hr_challenges (
 id UUID PRIMARY KEY, application_id UUID NOT NULL, revision INT NOT NULL,
 application_version BIGINT NOT NULL, actor_id UUID NOT NULL REFERENCES user_accounts(id), credentials_version BIGINT NOT NULL,
 calculation JSONB NOT NULL CHECK(jsonb_typeof(calculation)='object'), calculation_hash VARCHAR(64) NOT NULL,
 created_at TIMESTAMPTZ NOT NULL, expires_at TIMESTAMPTZ NOT NULL CHECK(expires_at>created_at),
 FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision)
);
CREATE TABLE leave_hr_certifications (
 id UUID PRIMARY KEY, application_id UUID NOT NULL UNIQUE, revision INT NOT NULL,
 challenge_id UUID NOT NULL UNIQUE REFERENCES leave_hr_challenges(id), route_id UUID NOT NULL REFERENCES leave_application_routes(id),
 actor_id UUID NOT NULL REFERENCES user_accounts(id), transaction_id UUID NOT NULL UNIQUE REFERENCES leave_transactions(id),
 calculation JSONB NOT NULL CHECK(jsonb_typeof(calculation)='object'),
 certified_charge NUMERIC(14,3) NOT NULL CHECK(certified_charge>0 AND certified_charge<>'NaN'::numeric),
 balance_before NUMERIC(14,3) NOT NULL CHECK(balance_before>=certified_charge AND balance_before<>'NaN'::numeric),
 balance_after NUMERIC(14,3) NOT NULL CHECK(balance_after=balance_before-certified_charge),
 effective_date DATE NOT NULL, signed_at TIMESTAMPTZ NOT NULL,
 png BYTEA NOT NULL CHECK(octet_length(png) BETWEEN 50 AND 102400),
 sha256 VARCHAR(64) NOT NULL CHECK(sha256=encode(sha256(png),'hex')),
 width INT NOT NULL CHECK(width=600),height INT NOT NULL CHECK(height=200),
 FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision)
);
ALTER TABLE leave_application_events ADD COLUMN hr_certification_id UUID REFERENCES leave_hr_certifications(id);
CREATE UNIQUE INDEX leave_finalization_reference ON leave_transactions(source,reference) WHERE source='HR_FINALIZATION';
CREATE INDEX leave_pending_hr ON leave_applications(submitted_at,id) WHERE status='PENDING_HR_CERTIFICATION';
CREATE INDEX leave_hr_challenge_application ON leave_hr_challenges(application_id);

CREATE FUNCTION verify_hr_finalization() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE a leave_applications%ROWTYPE; h leave_hr_certifications%ROWTYPE; app_id UUID;
BEGIN
 IF TG_TABLE_NAME='leave_applications' THEN app_id=NEW.id; ELSE app_id=NEW.application_id; END IF;
 SELECT * INTO a FROM leave_applications WHERE id=app_id;
 SELECT * INTO h FROM leave_hr_certifications WHERE application_id=app_id;
 IF a.status<>'FINALIZED' THEN
  IF h.id IS NOT NULL THEN RAISE EXCEPTION 'HR evidence requires finalized application' USING ERRCODE='23514'; END IF;
  RETURN NULL;
 END IF;
 IF h.id IS NULL OR h.revision<>a.revision OR NOT EXISTS(
  SELECT 1 FROM leave_hr_challenges c JOIN leave_application_routes r ON r.id=h.route_id
  JOIN leave_transactions t ON t.id=h.transaction_id JOIN leave_accounts account ON account.id=t.leave_account_id
  WHERE c.id=h.challenge_id AND c.application_id=a.id AND c.revision=a.revision AND c.actor_id=h.actor_id
   AND a.version=c.application_version+1 AND c.created_at<=h.signed_at AND c.expires_at>h.signed_at
   AND c.calculation=h.calculation AND r.application_id=a.id AND r.revision=a.revision
   AND r.stage='HR_CERTIFICATION' AND r.authority_type='HR_CERTIFIER' AND r.approver_id=h.actor_id
   AND t.source='HR_FINALIZATION' AND t.reference=a.id::text AND t.transaction_type='DEDUCTION'
   AND t.amount=h.certified_charge AND t.created_by=h.actor_id AND t.effective_date=h.effective_date
   AND account.employee_id=a.employee_id AND account.leave_type_id=a.leave_type_id
   AND h.effective_date=(h.signed_at AT TIME ZONE 'Asia/Manila')::date
   AND (h.calculation#>>'{deduction,calculation,complete}')::boolean IS TRUE
   AND h.calculation->'blockers'='[]'::jsonb
   AND h.calculation->>'clearanceId' IS NOT NULL
   AND (h.calculation#>>'{deduction,calculation,chargeableUnits}')::numeric=h.certified_charge
   AND (h.calculation#>>'{deduction,balance,currentBalance}')::numeric=h.balance_before
   AND (h.calculation#>>'{deduction,projectedBalance}')::numeric=h.balance_after
   AND h.calculation#>>'{deduction,balance,accountId}'=account.id::text) THEN
  RAISE EXCEPTION 'Finalization requires matching signed calculation, route and deduction' USING ERRCODE='23514';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM leave_application_events e WHERE e.application_id=a.id AND e.revision=a.revision
  AND e.hr_certification_id=h.id AND e.route_id=h.route_id AND e.actor_id=h.actor_id AND e.occurred_at=h.signed_at
  AND e.action='HR_CERTIFIED_FINALIZED' AND e.stage='HR_CERTIFICATION') THEN
  RAISE EXCEPTION 'Finalization requires history' USING ERRCODE='23514'; END IF;
 RETURN NULL;
END $$;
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
 ELSIF OLD.status='PENDING_HR_CERTIFICATION' THEN
  IF NEW.status<>'FINALIZED' OR NEW.version<>OLD.version+1 OR
   (to_jsonb(NEW)-ARRAY['status','version','updated_at']) IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['status','version','updated_at']) THEN
   RAISE EXCEPTION 'Only signed HR finalization is allowed' USING ERRCODE='23514'; END IF;
 ELSIF OLD.status IN ('FINALIZED','DISAPPROVED') THEN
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
 IF app.status IN ('RETURNED_FOR_CORRECTION','PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','DISAPPROVED','FINALIZED') THEN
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
 IF app.status IN ('PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','DISAPPROVED','FINALIZED') AND NOT EXISTS(
  SELECT 1 FROM leave_application_routes r JOIN leave_application_events e ON e.route_id=r.id
  WHERE r.application_id=app.id AND r.revision=app.revision AND r.stage='APPROVING_AUTHORITY'
  AND e.application_id=app.id AND e.revision=app.revision AND e.action='ROUTED_TO_APPROVING_AUTHORITY'
  AND e.head_action_id=decision.id) THEN
  RAISE EXCEPTION 'Recommendation requires approving authority routing' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE OR REPLACE FUNCTION verify_authority_decision_state() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE app leave_applications%ROWTYPE; d leave_authority_decisions%ROWTYPE; app_id UUID;
BEGIN
 IF TG_TABLE_NAME='leave_applications' THEN app_id=NEW.id; ELSE app_id=NEW.application_id; END IF;
 SELECT * INTO app FROM leave_applications WHERE id=app_id;
 SELECT * INTO d FROM leave_authority_decisions WHERE application_id=app_id AND revision=app.revision;
 IF app.status NOT IN ('PENDING_HR_CERTIFICATION','DISAPPROVED','FINALIZED') THEN
  IF d.id IS NOT NULL THEN RAISE EXCEPTION 'Decision requires completed transition' USING ERRCODE='23514'; END IF;
  RETURN NULL;
 END IF;
 IF d.id IS NULL OR (app.status='DISAPPROVED')<>(d.action='DISAPPROVE') THEN
  RAISE EXCEPTION 'Final state requires matching decision' USING ERRCODE='23514'; END IF;
 IF NOT EXISTS(
  SELECT 1 FROM leave_authority_challenges c JOIN leave_application_routes r ON r.id=d.route_id
  JOIN leave_head_actions h ON h.id=d.head_action_id
  WHERE c.id=d.challenge_id AND c.application_id=app_id AND c.revision=app.revision AND c.actor_id=d.actor_id
  AND app.version=c.application_version+CASE WHEN app.status='FINALIZED' THEN 2 ELSE 1 END AND c.action=d.action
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
CREATE CONSTRAINT TRIGGER hr_transition_complete AFTER UPDATE ON leave_applications
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_hr_finalization();
CREATE CONSTRAINT TRIGGER hr_evidence_complete AFTER INSERT ON leave_hr_certifications
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_hr_finalization();

CREATE FUNCTION verify_hr_event() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF (NEW.action='HR_CERTIFIED_FINALIZED')<>(NEW.hr_certification_id IS NOT NULL) THEN
  RAISE EXCEPTION 'HR event requires exclusive certification evidence' USING ERRCODE='23514'; END IF;
 IF NEW.hr_certification_id IS NOT NULL AND (NEW.authority_decision_id IS NOT NULL OR NEW.head_action_id IS NOT NULL
  OR NEW.applicant_signature_id IS NOT NULL OR NEW.remarks IS NOT NULL OR NOT EXISTS(
  SELECT 1 FROM leave_hr_certifications h WHERE h.id=NEW.hr_certification_id AND h.application_id=NEW.application_id
   AND h.revision=NEW.revision AND h.actor_id=NEW.actor_id AND h.route_id=NEW.route_id
   AND h.signed_at=NEW.occurred_at AND NEW.stage='HR_CERTIFICATION')) THEN
  RAISE EXCEPTION 'HR event evidence does not match' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER hr_event_valid BEFORE INSERT ON leave_application_events FOR EACH ROW EXECUTE FUNCTION verify_hr_event();

CREATE FUNCTION verify_finalization_deduction() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE available NUMERIC;
BEGIN
 IF NEW.source<>'HR_FINALIZATION' THEN RETURN NEW; END IF;
 IF NEW.transaction_type<>'DEDUCTION' OR NOT EXISTS(
  SELECT 1 FROM leave_applications a JOIN leave_accounts account ON account.id=NEW.leave_account_id
  JOIN leave_application_routes r ON r.application_id=a.id AND r.revision=a.revision
  WHERE a.id::text=NEW.reference AND a.status='PENDING_HR_CERTIFICATION'
   AND account.employee_id=a.employee_id AND account.leave_type_id=a.leave_type_id
   AND r.stage='HR_CERTIFICATION' AND r.approver_id=NEW.created_by) THEN
  RAISE EXCEPTION 'Deduction requires pending routed application and matching account' USING ERRCODE='23514'; END IF;
 PERFORM 1 FROM leave_accounts WHERE id=NEW.leave_account_id FOR UPDATE;
 SELECT coalesce(sum(CASE WHEN transaction_type IN ('DEDUCTION','ADJUSTMENT_DEBIT') THEN -amount ELSE amount END),0)
  INTO available FROM leave_transactions WHERE leave_account_id=NEW.leave_account_id AND effective_date<=NEW.effective_date;
 IF available<NEW.amount THEN RAISE EXCEPTION 'Insufficient credits for finalization' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER finalization_deduction_valid BEFORE INSERT ON leave_transactions FOR EACH ROW EXECUTE FUNCTION verify_finalization_deduction();
CREATE FUNCTION require_finalization_deduction_evidence() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.source='HR_FINALIZATION' AND NOT EXISTS(SELECT 1 FROM leave_hr_certifications h JOIN leave_applications a ON a.id=h.application_id
  WHERE h.transaction_id=NEW.id AND a.status='FINALIZED' AND a.id::text=NEW.reference) THEN
  RAISE EXCEPTION 'Deduction cannot commit without finalized certification' USING ERRCODE='23514'; END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER finalization_deduction_complete AFTER INSERT ON leave_transactions
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_finalization_deduction_evidence();
DO $$ DECLARE t TEXT; BEGIN
 FOREACH t IN ARRAY ARRAY['leave_hr_challenges','leave_hr_certifications'] LOOP
  EXECUTE format('CREATE TRIGGER immutable BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation()',t);
  EXECUTE format('CREATE TRIGGER no_truncate BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation()',t);
 END LOOP;
END $$;
