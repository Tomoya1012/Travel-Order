-- Additive UAT policy revision. Existing signed rows and stored PDF bytes are not rewritten.
ALTER TABLE leave_applications ADD COLUMN direct_head_assignment_id UUID REFERENCES signing_authorities(id);
ALTER TABLE leave_applications ADD COLUMN direct_head_version BIGINT;
ALTER TABLE leave_applications ADD CONSTRAINT direct_head_identity_pair CHECK
 ((direct_head_assignment_id IS NULL)=(direct_head_version IS NULL));
ALTER TABLE leave_authority_decisions ALTER COLUMN head_action_id DROP NOT NULL;
ALTER TABLE leave_authority_challenges ADD COLUMN allocation_mode VARCHAR(20) NOT NULL DEFAULT 'LEGACY';
ALTER TABLE leave_authority_decisions ADD COLUMN allocation_mode VARCHAR(20) NOT NULL DEFAULT 'LEGACY';
-- _check protects challenge expiry; _check1 is the legacy paid-allocation rule.
ALTER TABLE leave_authority_challenges DROP CONSTRAINT leave_authority_challenges_check1;
-- Keep the signature hash check; only replace the legacy allocation check.
ALTER TABLE leave_authority_decisions DROP CONSTRAINT leave_authority_decisions_check1;
ALTER TABLE leave_authority_challenges ADD CONSTRAINT authority_challenge_allocation CHECK (
 (action='DISAPPROVE' AND remarks IS NOT NULL AND btrim(remarks)<>'' AND days_with_pay IS NULL AND days_without_pay IS NULL AND other_particulars IS NULL AND allocation_mode IN ('LEGACY','HR_DERIVED')) OR
 (action='APPROVE' AND ((allocation_mode='LEGACY' AND days_with_pay IS NOT NULL AND days_without_pay IS NOT NULL AND days_with_pay BETWEEN 0 AND 366 AND days_without_pay BETWEEN 0 AND 366) OR
 (allocation_mode='HR_DERIVED' AND days_with_pay IS NULL AND days_without_pay IS NULL AND other_particulars IS NULL))));
ALTER TABLE leave_authority_decisions ADD CONSTRAINT authority_decision_allocation CHECK (
 (action='DISAPPROVE' AND remarks IS NOT NULL AND btrim(remarks)<>'' AND days_with_pay IS NULL AND days_without_pay IS NULL AND other_particulars IS NULL AND allocation_mode IN ('LEGACY','HR_DERIVED')) OR
 (action='APPROVE' AND ((allocation_mode='LEGACY' AND days_with_pay IS NOT NULL AND days_without_pay IS NOT NULL AND days_with_pay BETWEEN 0 AND 366 AND days_without_pay BETWEEN 0 AND 366) OR
 (allocation_mode='HR_DERIVED' AND days_with_pay IS NULL AND days_without_pay IS NULL AND other_particulars IS NULL))));
ALTER TABLE leave_hr_certifications ALTER COLUMN transaction_id DROP NOT NULL;
ALTER TABLE leave_hr_certifications DROP CONSTRAINT leave_hr_certifications_certified_charge_check;
ALTER TABLE leave_hr_certifications ADD CONSTRAINT certified_charge_nonnegative CHECK(certified_charge>=0 AND certified_charge<>'NaN'::numeric);
ALTER TABLE leave_hr_certifications ADD COLUMN days_with_pay NUMERIC(14,3);
ALTER TABLE leave_hr_certifications ADD COLUMN days_without_pay NUMERIC(14,3);
ALTER TABLE leave_hr_certifications ADD CONSTRAINT certified_pay_pair CHECK (
 (days_with_pay IS NULL AND days_without_pay IS NULL AND certified_charge>0 AND transaction_id IS NOT NULL) OR
 (days_with_pay IS NOT NULL AND days_without_pay IS NOT NULL AND days_with_pay>=0 AND days_without_pay>=0
  AND days_with_pay<>'NaN'::numeric AND days_without_pay<>'NaN'::numeric AND days_with_pay+days_without_pay>0
  AND ((certified_charge>0 AND transaction_id IS NOT NULL AND days_with_pay=certified_charge AND days_without_pay=0)
   OR (certified_charge=0 AND transaction_id IS NULL AND days_with_pay=0 AND days_without_pay>0))));

-- Validate the direct route at submission time, then retain its immutable proof even
-- if the current office's Head changes. A role label or job title alone is insufficient.
CREATE FUNCTION validate_direct_head_submission() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='INSERT' THEN
  IF NEW.direct_head_assignment_id IS NOT NULL THEN RAISE EXCEPTION 'Direct route is selected only at submission' USING ERRCODE='23514'; END IF;
  RETURN NEW;
 END IF;
 IF OLD.status IN ('DRAFT','RETURNED_FOR_CORRECTION') AND NEW.status IN ('PENDING_DEPARTMENT_HEAD','PENDING_APPROVING_AUTHORITY') THEN
  IF EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=NEW.created_by AND r.code='MAYOR') THEN
   RAISE EXCEPTION 'Mayor-own-leave authority policy is undefined' USING ERRCODE='23514'; END IF;
  IF NEW.direct_head_assignment_id IS NOT NULL THEN
   IF NEW.status<>'PENDING_APPROVING_AUTHORITY' OR NOT EXISTS(
    SELECT 1 FROM signing_authorities s JOIN user_accounts u ON u.id=s.user_id
    JOIN user_roles ur ON ur.user_id=u.id JOIN roles role ON role.id=ur.role_id
    WHERE s.id=NEW.direct_head_assignment_id AND s.version=NEW.direct_head_version AND s.authority_type='DEPARTMENT_HEAD'
     AND s.user_id=NEW.created_by AND u.employee_id=NEW.employee_id AND s.department_id=NEW.department_id_snapshot
     AND s.active AND s.effective_from<=NEW.filing_date AND (s.effective_to IS NULL OR s.effective_to>=NEW.filing_date)
     AND u.enabled AND NOT u.account_locked AND NOT u.password_change_required AND role.code='DEPARTMENT_HEAD') THEN
    RAISE EXCEPTION 'Direct Mayor route requires the configured own-office employee Head' USING ERRCODE='23514'; END IF;
  ELSIF NEW.status<>'PENDING_DEPARTMENT_HEAD' THEN RAISE EXCEPTION 'Ordinary employee requires Department Head routing' USING ERRCODE='23514'; END IF;
 ELSIF ROW(NEW.direct_head_assignment_id,NEW.direct_head_version) IS DISTINCT FROM ROW(OLD.direct_head_assignment_id,OLD.direct_head_version) THEN
  RAISE EXCEPTION 'Direct route evidence changes only on signed submission' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER direct_head_submission_valid BEFORE INSERT OR UPDATE ON leave_applications
 FOR EACH ROW EXECUTE FUNCTION validate_direct_head_submission();

CREATE OR REPLACE FUNCTION verify_revision_capture() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM leave_applications a WHERE a.id=NEW.application_id AND a.revision=NEW.revision
  AND ((a.status='PENDING_DEPARTMENT_HEAD' AND a.direct_head_assignment_id IS NULL)
   OR (a.status='PENDING_APPROVING_AUTHORITY' AND a.direct_head_assignment_id IS NOT NULL))
  AND NEW.facts=to_jsonb(a)) THEN
  RAISE EXCEPTION 'Revision must capture the complete submitted application' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;

CREATE FUNCTION prevent_head_self_recommendation() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM leave_applications WHERE id=NEW.application_id
  AND (created_by=NEW.actor_id OR direct_head_assignment_id IS NOT NULL)) THEN
  RAISE EXCEPTION 'Department Head own leave cannot receive a recommendation' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER head_self_action_forbidden BEFORE INSERT ON leave_head_actions
 FOR EACH ROW EXECUTE FUNCTION prevent_head_self_recommendation();

CREATE OR REPLACE FUNCTION verify_hr_finalization() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE a leave_applications%ROWTYPE; h leave_hr_certifications%ROWTYPE; app_id UUID;
 account leave_accounts%ROWTYPE; d leave_authority_decisions%ROWTYPE; charge NUMERIC; actual_balance NUMERIC;
BEGIN
 IF TG_TABLE_NAME='leave_applications' THEN app_id=NEW.id; ELSE app_id=NEW.application_id; END IF;
 SELECT * INTO a FROM leave_applications WHERE id=app_id;
 SELECT * INTO h FROM leave_hr_certifications WHERE application_id=app_id;
 IF a.status<>'FINALIZED' THEN
  IF h.id IS NOT NULL THEN RAISE EXCEPTION 'HR evidence requires finalized application' USING ERRCODE='23514'; END IF;
  RETURN NULL;
 END IF;
 SELECT * INTO d FROM leave_authority_decisions WHERE application_id=app_id AND revision=a.revision;
 SELECT * INTO account FROM leave_accounts WHERE employee_id=a.employee_id AND leave_type_id=a.leave_type_id;
 charge:=(h.calculation#>>'{deduction,calculation,chargeableUnits}')::numeric;
 IF h.id IS NULL OR h.revision<>a.revision OR account.id IS NULL OR charge IS NULL OR charge<=0 OR charge='NaN'::numeric OR NOT EXISTS(
  SELECT 1 FROM leave_hr_challenges c JOIN leave_application_routes r ON r.id=h.route_id
  WHERE c.id=h.challenge_id AND c.application_id=a.id AND c.revision=a.revision AND c.actor_id=h.actor_id
   AND a.version=c.application_version+1 AND c.created_at<=h.signed_at AND c.expires_at>h.signed_at
   AND c.calculation=h.calculation AND r.application_id=a.id AND r.revision=a.revision
   AND r.stage='HR_CERTIFICATION' AND r.authority_type='HR_CERTIFIER' AND r.approver_id=h.actor_id
   AND h.actor_id<>a.created_by AND h.effective_date=(h.signed_at AT TIME ZONE 'Asia/Manila')::date
   AND (h.calculation#>>'{deduction,calculation,complete}')::boolean IS TRUE
   AND h.calculation->'blockers'='[]'::jsonb AND h.calculation->>'clearanceId' IS NOT NULL
   AND (h.calculation#>>'{deduction,balance,currentBalance}')::numeric=h.balance_before
   AND (h.calculation#>>'{deduction,projectedBalance}')::numeric=h.balance_after
   AND h.calculation#>>'{deduction,balance,accountId}'=account.id::text) THEN
  RAISE EXCEPTION 'Finalization requires matching signed calculation, account and route' USING ERRCODE='23514'; END IF;
 IF d.allocation_mode='HR_DERIVED' THEN
  IF h.days_with_pay IS DISTINCT FROM (CASE WHEN h.balance_before>=charge THEN charge ELSE 0 END)
   OR h.days_without_pay IS DISTINCT FROM (CASE WHEN h.balance_before>=charge THEN 0 ELSE charge END)
   OR h.certified_charge IS DISTINCT FROM h.days_with_pay
   OR (h.calculation#>>'{allocation,daysWithPay}')::numeric IS DISTINCT FROM h.days_with_pay
   OR (h.calculation#>>'{allocation,daysWithoutPay}')::numeric IS DISTINCT FROM h.days_without_pay
   OR (h.calculation#>>'{allocation,deduction}')::numeric IS DISTINCT FROM h.certified_charge
   OR (h.calculation#>>'{allocation,balanceAfter}')::numeric IS DISTINCT FROM h.balance_after THEN
   RAISE EXCEPTION 'Pay allocation must follow certified all-paid or all-unpaid rule' USING ERRCODE='23514'; END IF;
 ELSE
  IF h.certified_charge<>charge OR h.transaction_id IS NULL OR h.days_with_pay IS NOT NULL OR h.days_without_pay IS NOT NULL THEN
   RAISE EXCEPTION 'Legacy certification requires its paid deduction' USING ERRCODE='23514'; END IF;
 END IF;
 IF h.certified_charge>0 THEN
  IF NOT EXISTS(SELECT 1 FROM leave_transactions t WHERE t.id=h.transaction_id AND t.leave_account_id=account.id
   AND t.source='HR_FINALIZATION' AND t.reference=a.id::text AND t.transaction_type='DEDUCTION'
   AND t.amount=h.certified_charge AND t.created_by=h.actor_id AND t.effective_date=h.effective_date) THEN
   RAISE EXCEPTION 'Paid finalization requires exactly matching deduction' USING ERRCODE='23514'; END IF;
 ELSIF h.transaction_id IS NOT NULL OR EXISTS(SELECT 1 FROM leave_transactions WHERE source='HR_FINALIZATION' AND reference=a.id::text) THEN
  RAISE EXCEPTION 'Unpaid finalization must not post any deduction' USING ERRCODE='23514';
 END IF;
 SELECT sum(CASE WHEN transaction_type IN ('DEDUCTION','ADJUSTMENT_DEBIT') THEN -amount ELSE amount END) INTO actual_balance
 FROM leave_transactions WHERE leave_account_id=account.id AND effective_date<=h.effective_date;
 IF actual_balance IS DISTINCT FROM h.balance_after OR account.opening_as_of>h.effective_date THEN
  RAISE EXCEPTION 'Certified balance must reconcile to ledger' USING ERRCODE='23514'; END IF;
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
  IF NEW.status IN ('PENDING_DEPARTMENT_HEAD','PENDING_APPROVING_AUTHORITY') THEN
   IF NEW.revision<>OLD.revision+1 THEN RAISE EXCEPTION 'Resubmission requires a new revision' USING ERRCODE='23514'; END IF;
  ELSIF NEW.status='RETURNED_FOR_CORRECTION' THEN
   IF (to_jsonb(NEW)-ARRAY['leave_type_id','start_date','end_date','detail_kind','location','illness','remarks','commutation','partial_date','partial_fraction','version','updated_at'])
    IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['leave_type_id','start_date','end_date','detail_kind','location','illness','remarks','commutation','partial_date','partial_fraction','version','updated_at']) THEN
    RAISE EXCEPTION 'Only applicant correction fields are editable' USING ERRCODE='23514'; END IF;
  ELSE RAISE EXCEPTION 'Invalid correction transition' USING ERRCODE='23514'; END IF;
 ELSIF NEW.status NOT IN ('DRAFT','PENDING_DEPARTMENT_HEAD','PENDING_APPROVING_AUTHORITY') OR NEW.revision<>0 THEN
  RAISE EXCEPTION 'Invalid draft transition' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION capture_leave_revision() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.status IN ('PENDING_DEPARTMENT_HEAD','PENDING_APPROVING_AUTHORITY') AND OLD.status IN ('DRAFT','RETURNED_FOR_CORRECTION') THEN
  INSERT INTO leave_submission_revisions VALUES(NEW.id,NEW.revision,to_jsonb(NEW));
 END IF; RETURN NULL;
END $$;

CREATE OR REPLACE FUNCTION verify_leave_submission() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE app leave_applications%ROWTYPE; decision leave_head_actions%ROWTYPE;
BEGIN
 SELECT * INTO app FROM leave_applications WHERE id=NEW.id;
 IF app.status='DRAFT' THEN RETURN NULL; END IF;
 IF app.direct_head_assignment_id IS NOT NULL THEN
  IF app.status NOT IN ('PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','DISAPPROVED','FINALIZED')
   OR EXISTS(SELECT 1 FROM leave_head_actions WHERE application_id=app.id AND revision=app.revision)
   OR EXISTS(SELECT 1 FROM leave_application_routes WHERE application_id=app.id AND revision=app.revision AND stage='DEPARTMENT_HEAD')
   OR NOT EXISTS(SELECT 1 FROM leave_applicant_signatures s JOIN leave_signing_challenges c ON c.id=s.challenge_id
    WHERE s.application_id=app.id AND s.revision=app.revision AND s.signer_id=app.created_by
     AND c.application_id=app.id AND c.actor_id=s.signer_id AND s.signed_at=app.submitted_at)
   OR (SELECT count(*) FROM leave_application_events e JOIN leave_application_routes r ON r.id=e.route_id
    JOIN leave_applicant_signatures s ON s.id=e.applicant_signature_id
    WHERE e.application_id=app.id AND e.revision=app.revision AND e.actor_id=app.created_by
     AND s.application_id=app.id AND s.revision=app.revision AND s.signer_id=app.created_by
     AND r.application_id=app.id AND r.revision=app.revision AND r.stage='APPROVING_AUTHORITY'
     AND r.authority_type='MAYOR' AND r.approver_id<>app.created_by AND r.department_id=app.department_id_snapshot
     AND e.action IN ('SUBMITTED','EMPLOYEE_RESUBMITTED','ROUTED_TO_APPROVING_AUTHORITY'))<>2 THEN
   RAISE EXCEPTION 'Head own leave requires direct Mayor route, applicant evidence and no self recommendation' USING ERRCODE='23514';
  END IF;
  RETURN NULL;
 END IF;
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
  LEFT JOIN leave_head_actions h ON h.id=d.head_action_id
  WHERE c.id=d.challenge_id AND c.application_id=app_id AND c.revision=app.revision AND c.actor_id=d.actor_id
  AND app.version=c.application_version+CASE WHEN app.status='FINALIZED' THEN 2 ELSE 1 END AND c.action=d.action
  AND ROW(c.remarks,c.days_with_pay,c.days_without_pay,c.other_particulars,c.allocation_mode) IS NOT DISTINCT FROM
      ROW(d.remarks,d.days_with_pay,d.days_without_pay,d.other_particulars,d.allocation_mode)
  AND d.signed_at>=c.created_at AND d.signed_at<c.expires_at
  AND r.application_id=app_id AND r.revision=app.revision AND r.stage='APPROVING_AUTHORITY'
  AND r.approver_id=d.actor_id AND r.authority_type=d.authority_type
  AND d.actor_id<>app.created_by AND ((app.direct_head_assignment_id IS NULL AND h.application_id=app_id AND h.revision=app.revision AND h.action IN ('FOR_APPROVAL','FOR_DISAPPROVAL')) OR (app.direct_head_assignment_id IS NOT NULL AND d.head_action_id IS NULL AND d.authority_type='MAYOR'))) THEN
  RAISE EXCEPTION 'Decision evidence does not match routed revision and signed intent' USING ERRCODE='23514'; END IF;
 IF d.action='APPROVE' AND d.allocation_mode='LEGACY' AND d.days_with_pay+d.days_without_pay<>app.working_days THEN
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

CREATE OR REPLACE FUNCTION validate_workflow_event_append() RETURNS TRIGGER LANGUAGE plpgsql AS $$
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
 IF NEW.action IN ('SUBMITTED','EMPLOYEE_RESUBMITTED','ROUTED_TO_DEPARTMENT_HEAD') OR (NEW.action='ROUTED_TO_APPROVING_AUTHORITY' AND NEW.applicant_signature_id IS NOT NULL) THEN
  SELECT * INTO s FROM leave_applicant_signatures WHERE id=NEW.applicant_signature_id;
  IF NOT FOUND OR a.status<>(CASE WHEN a.direct_head_assignment_id IS NULL THEN 'PENDING_DEPARTMENT_HEAD' ELSE 'PENDING_APPROVING_AUTHORITY' END) OR NEW.stage<>(CASE WHEN a.direct_head_assignment_id IS NULL THEN 'DEPARTMENT_HEAD' ELSE 'APPROVING_AUTHORITY' END) OR (a.direct_head_assignment_id IS NOT NULL AND (r.authority_type<>'MAYOR' OR r.approver_id=a.created_by OR NEW.action='ROUTED_TO_DEPARTMENT_HEAD')) OR (a.direct_head_assignment_id IS NULL AND NEW.action='ROUTED_TO_APPROVING_AUTHORITY')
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

CREATE OR REPLACE FUNCTION verify_workflow_event_transition() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE expected_state TEXT;
BEGIN
 expected_state=CASE
  WHEN NEW.action IN ('SUBMITTED','EMPLOYEE_RESUBMITTED') AND NEW.stage='APPROVING_AUTHORITY' THEN 'PENDING_APPROVING_AUTHORITY'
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

CREATE OR REPLACE FUNCTION validate_form6_document() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM leave_applications a JOIN leave_hr_certifications h ON h.application_id=a.id
  WHERE a.id=NEW.application_id AND a.status='FINALIZED' AND a.revision=NEW.revision
   AND h.id=NEW.certification_id AND h.revision=NEW.revision AND NEW.generated_at>=h.signed_at
   AND NEW.evidence->'submission'=(SELECT facts FROM leave_submission_revisions WHERE application_id=a.id AND revision=a.revision)
   AND NEW.evidence->'hr'=to_jsonb(h)-'png') THEN
  RAISE EXCEPTION 'Form 6 requires matching finalized historical evidence' USING ERRCODE='23514';
 END IF;
 IF NEW.evidence->'applicant' IS DISTINCT FROM
  (SELECT to_jsonb(s)-'png' FROM leave_applicant_signatures s WHERE application_id=NEW.application_id AND revision=NEW.revision)
 OR NEW.evidence->'head' IS DISTINCT FROM
  COALESCE((SELECT to_jsonb(h)-'png' FROM leave_head_actions h WHERE application_id=NEW.application_id AND revision=NEW.revision),'null'::jsonb)
 OR NEW.evidence->'authority' IS DISTINCT FROM
  (SELECT to_jsonb(d)-'png' FROM leave_authority_decisions d WHERE application_id=NEW.application_id AND revision=NEW.revision)
 OR NEW.evidence->'routes' IS DISTINCT FROM
  (SELECT jsonb_agg(to_jsonb(r) ORDER BY stage) FROM leave_application_routes r WHERE application_id=NEW.application_id AND revision=NEW.revision) THEN
  RAISE EXCEPTION 'Form 6 signature and routing evidence must match' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
