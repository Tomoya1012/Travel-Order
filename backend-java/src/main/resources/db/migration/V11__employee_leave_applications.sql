
CREATE TABLE leave_intake_clearances (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), employee_id UUID NOT NULL REFERENCES employees(id),
 valid_from DATE NOT NULL, valid_to DATE NOT NULL, calendar_hash VARCHAR(64) NOT NULL CHECK (calendar_hash ~ '^[0-9a-f]{64}$'),
 source_reference VARCHAR(200) NOT NULL CHECK (btrim(source_reference)<>''), verified_by UUID NOT NULL REFERENCES user_accounts(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), active BOOLEAN NOT NULL DEFAULT true,
 CHECK(valid_to>=valid_from AND valid_to-valid_from<366)
);
CREATE INDEX intake_clearance_employee_dates ON leave_intake_clearances(employee_id,valid_from,valid_to) WHERE active;

CREATE TABLE leave_applications (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), reference VARCHAR(40) NOT NULL UNIQUE,
 employee_id UUID NOT NULL REFERENCES employees(id), created_by UUID NOT NULL REFERENCES user_accounts(id),
 status VARCHAR(40) NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','PENDING_DEPARTMENT_HEAD')),
 leave_type_id UUID REFERENCES leave_types(id), start_date DATE, end_date DATE,
 detail_kind VARCHAR(30) CHECK(detail_kind IN ('WITHIN_PHILIPPINES','ABROAD','IN_HOSPITAL','OUT_PATIENT')),
 location VARCHAR(500), illness VARCHAR(1000), remarks VARCHAR(1000),
 commutation VARCHAR(20) CHECK(commutation IN ('REQUESTED','NOT_REQUESTED')),
 partial_date DATE, partial_fraction NUMERIC(4,3) CHECK(partial_fraction IN (0.500,1.000)),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(), version BIGINT NOT NULL DEFAULT 0,
 submitted_at TIMESTAMPTZ, filing_date DATE, working_days NUMERIC(8,3) CHECK(working_days<>'NaN'::numeric), estimated_charge NUMERIC(14,3) CHECK(estimated_charge<>'NaN'::numeric),
 calculation_snapshot JSONB, clearance_id UUID REFERENCES leave_intake_clearances(id),
 employee_no_snapshot VARCHAR(50), first_name_snapshot VARCHAR(100), last_name_snapshot VARCHAR(100),
 middle_name_snapshot VARCHAR(100), suffix_snapshot VARCHAR(20), department_id_snapshot UUID REFERENCES departments(id),
 department_snapshot VARCHAR(200), position_snapshot VARCHAR(200), salary_snapshot NUMERIC(14,2),
 leave_code_snapshot VARCHAR(50), leave_name_snapshot VARCHAR(150),
 CHECK(start_date IS NULL OR end_date IS NULL OR (end_date>=start_date AND end_date-start_date<366)),
 CHECK((partial_date IS NULL)=(partial_fraction IS NULL)),
 CHECK(partial_date IS NULL OR (start_date IS NOT NULL AND end_date IS NOT NULL AND partial_date BETWEEN start_date AND end_date)),
 CHECK(status='DRAFT' OR (submitted_at IS NOT NULL AND filing_date IS NOT NULL AND leave_type_id IS NOT NULL
 AND start_date IS NOT NULL AND end_date IS NOT NULL AND detail_kind IS NOT NULL AND commutation IS NOT NULL
 AND working_days IS NOT NULL AND estimated_charge IS NOT NULL AND working_days>0 AND estimated_charge>0 AND calculation_snapshot IS NOT NULL AND clearance_id IS NOT NULL
 AND employee_no_snapshot IS NOT NULL AND first_name_snapshot IS NOT NULL AND last_name_snapshot IS NOT NULL
 AND department_id_snapshot IS NOT NULL AND department_snapshot IS NOT NULL AND position_snapshot IS NOT NULL
 AND salary_snapshot IS NOT NULL AND leave_code_snapshot IS NOT NULL AND leave_name_snapshot IS NOT NULL))
);
CREATE INDEX leave_application_owner_history ON leave_applications(employee_id,created_at DESC,id);
CREATE TABLE leave_signing_challenges (
 id UUID PRIMARY KEY, application_id UUID NOT NULL REFERENCES leave_applications(id) ON DELETE CASCADE,
 actor_id UUID NOT NULL REFERENCES user_accounts(id), application_version BIGINT NOT NULL, credentials_version BIGINT NOT NULL,
 intent_hash VARCHAR(64) NOT NULL CHECK(intent_hash ~ '^[0-9a-f]{64}$'),
 created_at TIMESTAMPTZ NOT NULL, expires_at TIMESTAMPTZ NOT NULL CHECK(expires_at>created_at)
);
CREATE INDEX signing_challenge_application ON leave_signing_challenges(application_id);
CREATE TABLE leave_applicant_signatures (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), application_id UUID NOT NULL UNIQUE REFERENCES leave_applications(id),
 challenge_id UUID NOT NULL UNIQUE REFERENCES leave_signing_challenges(id), signer_id UUID NOT NULL REFERENCES user_accounts(id),
 signed_at TIMESTAMPTZ NOT NULL, action VARCHAR(30) NOT NULL CHECK(action='APPLICANT_SUBMISSION'),
 png BYTEA NOT NULL CHECK(octet_length(png) BETWEEN 50 AND 102400),
 sha256 VARCHAR(64) NOT NULL CHECK(sha256 ~ '^[0-9a-f]{64}$'),
 width INT NOT NULL CHECK(width=600), height INT NOT NULL CHECK(height=200),
 CHECK(sha256=encode(sha256(png),'hex'))
);
CREATE TABLE leave_application_routes (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), application_id UUID NOT NULL UNIQUE REFERENCES leave_applications(id),
 authority_assignment_id UUID NOT NULL REFERENCES signing_authorities(id), approver_id UUID NOT NULL REFERENCES user_accounts(id),
 department_id UUID NOT NULL REFERENCES departments(id), approver_name VARCHAR(200) NOT NULL,
 authority_version BIGINT NOT NULL, routed_at TIMESTAMPTZ NOT NULL,
 stage VARCHAR(40) NOT NULL CHECK(stage='DEPARTMENT_HEAD')
);
CREATE INDEX leave_route_approver ON leave_application_routes(approver_id,stage);
CREATE TABLE leave_application_events (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), application_id UUID NOT NULL REFERENCES leave_applications(id),
 actor_id UUID NOT NULL REFERENCES user_accounts(id), occurred_at TIMESTAMPTZ NOT NULL,
 action VARCHAR(40) NOT NULL CHECK(action IN ('SUBMITTED','ROUTED_TO_DEPARTMENT_HEAD')),
 stage VARCHAR(40) NOT NULL CHECK(stage='DEPARTMENT_HEAD'),
 UNIQUE(application_id,action)
);
CREATE INDEX leave_events_history ON leave_application_events(application_id,occurred_at,id);

CREATE FUNCTION guard_leave_application() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='INSERT' THEN
  IF NEW.status<>'DRAFT' THEN RAISE EXCEPTION 'Applications must begin as drafts' USING ERRCODE='23514'; END IF;
  RETURN NEW;
 END IF;
 IF OLD.status<>'DRAFT' THEN RAISE EXCEPTION 'Submitted applications are immutable in this milestone' USING ERRCODE='23514'; END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 IF ROW(NEW.id,NEW.employee_id,NEW.created_by,NEW.reference,NEW.created_at) IS DISTINCT FROM
    ROW(OLD.id,OLD.employee_id,OLD.created_by,OLD.reference,OLD.created_at) THEN
  RAISE EXCEPTION 'Application ownership and reference are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER leave_application_guard BEFORE INSERT OR UPDATE OR DELETE ON leave_applications FOR EACH ROW EXECUTE FUNCTION guard_leave_application();

CREATE FUNCTION verify_leave_submission() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE app leave_applications%ROWTYPE;
BEGIN
 SELECT * INTO app FROM leave_applications WHERE id=NEW.id;
 IF app.status='PENDING_DEPARTMENT_HEAD' THEN
  IF NOT EXISTS(SELECT 1 FROM leave_applicant_signatures s JOIN leave_signing_challenges c ON c.id=s.challenge_id
    JOIN user_accounts u ON u.id=s.signer_id WHERE s.application_id=app.id AND c.application_id=app.id
    AND c.actor_id=s.signer_id AND u.employee_id=app.employee_id AND s.signed_at=app.submitted_at)
  OR NOT EXISTS(SELECT 1 FROM leave_application_routes r JOIN signing_authorities a ON a.id=r.authority_assignment_id
    WHERE r.application_id=app.id AND r.department_id=app.department_id_snapshot AND r.approver_id=a.user_id
    AND a.department_id=r.department_id AND a.authority_type='DEPARTMENT_HEAD')
  OR (SELECT count(*) FROM leave_application_events e WHERE e.application_id=app.id)<>2
  THEN RAISE EXCEPTION 'Submission requires signature, department route and history' USING ERRCODE='23514'; END IF;
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER leave_submission_complete AFTER INSERT OR UPDATE ON leave_applications
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_leave_submission();

CREATE FUNCTION require_submitted_leave_child() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM leave_applications WHERE id=NEW.application_id AND status='PENDING_DEPARTMENT_HEAD') THEN
  RAISE EXCEPTION 'Submission artifacts require a submitted application' USING ERRCODE='23514';
 END IF; RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER signature_submitted AFTER INSERT ON leave_applicant_signatures DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_submitted_leave_child();
CREATE CONSTRAINT TRIGGER route_submitted AFTER INSERT ON leave_application_routes DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_submitted_leave_child();
CREATE CONSTRAINT TRIGGER event_submitted AFTER INSERT ON leave_application_events DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_submitted_leave_child();

CREATE TRIGGER signature_immutable BEFORE UPDATE OR DELETE ON leave_applicant_signatures FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER route_immutable BEFORE UPDATE OR DELETE ON leave_application_routes FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER event_immutable BEFORE UPDATE OR DELETE ON leave_application_events FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER challenge_immutable BEFORE UPDATE ON leave_signing_challenges FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER clearance_no_delete BEFORE DELETE ON leave_intake_clearances FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER applications_no_truncate BEFORE TRUNCATE ON leave_applications FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER signatures_no_truncate BEFORE TRUNCATE ON leave_applicant_signatures FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER routes_no_truncate BEFORE TRUNCATE ON leave_application_routes FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER events_no_truncate BEFORE TRUNCATE ON leave_application_events FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

CREATE FUNCTION protect_intake_clearance() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF (to_jsonb(NEW)-'active') IS DISTINCT FROM (to_jsonb(OLD)-'active') OR (NEW.active AND NOT OLD.active) THEN
  RAISE EXCEPTION 'Readiness evidence is immutable; record a new verification' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER clearance_evidence_immutable BEFORE UPDATE ON leave_intake_clearances FOR EACH ROW EXECUTE FUNCTION protect_intake_clearance();
CREATE TRIGGER clearance_no_truncate BEFORE TRUNCATE ON leave_intake_clearances FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER challenge_no_truncate BEFORE TRUNCATE ON leave_signing_challenges FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
