-- No historical evidence or PDF is backfilled or changed.
CREATE TABLE leave_supporting_documents (
 id UUID PRIMARY KEY,
 application_id UUID NOT NULL REFERENCES leave_applications(id),
 revision INTEGER NOT NULL CHECK(revision>=0),
 category VARCHAR(30) NOT NULL CHECK(category IN ('MEDICAL_CERTIFICATE','AFFIDAVIT','TRAVEL_AUTHORITY','OTHER_REQUIRED_SUPPORT')),
 filename VARCHAR(100) NOT NULL CHECK(length(filename)>0 AND filename !~ '[\\/\r\n]'),
 mime VARCHAR(30) NOT NULL CHECK(mime IN ('application/pdf','image/png','image/jpeg')),
 validation VARCHAR(40) NOT NULL CHECK(validation='SIGNATURE_AND_CONTENT_VALIDATED'),
 content BYTEA NOT NULL CHECK(octet_length(content) BETWEEN 1 AND 2097152)
 CHECK((mime='application/pdf' AND substring(content FROM 1 FOR 5)=decode('255044462d','hex'))
 OR (mime='image/png' AND substring(content FROM 1 FOR 8)=decode('89504e470d0a1a0a','hex'))
 OR (mime='image/jpeg' AND substring(content FROM 1 FOR 2)=decode('ffd8','hex'))),
 byte_size INTEGER NOT NULL CHECK(byte_size=octet_length(content)),
 sha256 VARCHAR(64) NOT NULL CHECK(sha256=encode(sha256(content),'hex')),
 uploaded_at TIMESTAMPTZ NOT NULL,
 uploaded_by UUID NOT NULL REFERENCES user_accounts(id),
 supersedes UUID UNIQUE REFERENCES leave_supporting_documents(id)
);
CREATE INDEX supporting_application_revision ON leave_supporting_documents(application_id,revision);
CREATE TABLE leave_supporting_reviews (
 document_id UUID PRIMARY KEY REFERENCES leave_supporting_documents(id),
 decision VARCHAR(10) NOT NULL CHECK(decision IN ('ACCEPTED','REJECTED')),
 reviewer UUID NOT NULL REFERENCES user_accounts(id),
 reviewed_at TIMESTAMPTZ NOT NULL,
 remarks VARCHAR(1000) NOT NULL CHECK(length(trim(remarks)) BETWEEN 1 AND 1000),
 route_id UUID NOT NULL REFERENCES leave_application_routes(id)
);
CREATE FUNCTION guard_supporting_upload() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE a leave_applications; expected_revision INTEGER;
BEGIN
 SELECT * INTO a FROM leave_applications WHERE id=NEW.application_id FOR UPDATE;
 expected_revision:=a.revision+CASE WHEN a.status='RETURNED_FOR_CORRECTION' THEN 1 ELSE 0 END;
 IF a.status NOT IN ('DRAFT','RETURNED_FOR_CORRECTION') OR NEW.revision<>expected_revision
 OR NEW.uploaded_by<>a.created_by THEN
  RAISE EXCEPTION 'Supporting upload requires owning editable revision' USING ERRCODE='23514';
 END IF;
 IF (SELECT count(*) FROM leave_supporting_documents WHERE application_id=a.id AND revision=expected_revision)>=10 THEN
  RAISE EXCEPTION 'Supporting revision upload limit reached' USING ERRCODE='23514';
 END IF;
 IF NEW.supersedes IS NOT NULL AND NOT EXISTS(SELECT 1 FROM leave_supporting_documents d
  WHERE d.id=NEW.supersedes AND d.application_id=a.id AND d.revision=NEW.revision AND d.category=NEW.category) THEN
  RAISE EXCEPTION 'Replacement must reference the same editable revision/category' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER supporting_upload_valid BEFORE INSERT ON leave_supporting_documents FOR EACH ROW EXECUTE FUNCTION guard_supporting_upload();
CREATE FUNCTION guard_supporting_review() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE d leave_supporting_documents; a leave_applications;
BEGIN
 SELECT * INTO d FROM leave_supporting_documents WHERE id=NEW.document_id;
 SELECT * INTO a FROM leave_applications WHERE id=d.application_id FOR UPDATE;
 IF a.status<>'PENDING_HR_CERTIFICATION' OR a.revision<>d.revision
 OR EXISTS(SELECT 1 FROM leave_supporting_documents WHERE supersedes=d.id)
 OR NOT EXISTS(SELECT 1 FROM leave_application_routes r JOIN signing_authorities s ON s.id=r.authority_assignment_id
  WHERE r.id=NEW.route_id AND r.application_id=a.id AND r.revision=a.revision AND r.stage='HR_CERTIFICATION'
  AND r.approver_id=NEW.reviewer AND s.user_id=NEW.reviewer AND s.version=r.authority_version
  AND s.active AND s.authority_type='HR_CERTIFIER'
  AND s.effective_from<=(NEW.reviewed_at AT TIME ZONE 'Asia/Manila')::date
  AND (s.effective_to IS NULL OR s.effective_to>=(NEW.reviewed_at AT TIME ZONE 'Asia/Manila')::date)) THEN
  RAISE EXCEPTION 'Review requires current routed HR and pending evidence' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER supporting_review_valid BEFORE INSERT ON leave_supporting_reviews FOR EACH ROW EXECUTE FUNCTION guard_supporting_review();
CREATE TRIGGER supporting_document_immutable BEFORE UPDATE OR DELETE ON leave_supporting_documents FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER supporting_document_no_truncate BEFORE TRUNCATE ON leave_supporting_documents FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER supporting_review_immutable BEFORE UPDATE OR DELETE ON leave_supporting_reviews FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER supporting_review_no_truncate BEFORE TRUNCATE ON leave_supporting_reviews FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

-- HR-attested prospective configuration. No inferred names or seeded agency facts.
CREATE TABLE form6_agency_configuration (
 id INTEGER PRIMARY KEY CHECK(id=1),
 agency_name VARCHAR(200) NOT NULL CHECK(length(trim(agency_name))>0),
 verified_by UUID NOT NULL REFERENCES user_accounts(id),
 verified_at TIMESTAMPTZ NOT NULL,
 reference VARCHAR(200) NOT NULL CHECK(length(trim(reference))>0)
);
CREATE TABLE form6_authority_configuration (
 user_id UUID PRIMARY KEY REFERENCES user_accounts(id),
 printed_name VARCHAR(200) NOT NULL CHECK(length(trim(printed_name))>0),
 printed_title VARCHAR(200) NOT NULL CHECK(length(trim(printed_title))>0),
 verified_by UUID NOT NULL REFERENCES user_accounts(id),
 verified_at TIMESTAMPTZ NOT NULL,
 reference VARCHAR(200) NOT NULL CHECK(length(trim(reference))>0)
);
CREATE TABLE leave_form6_prospective_facts (
 evidence_id UUID PRIMARY KEY,
 application_id UUID NOT NULL REFERENCES leave_applications(id),
 revision INTEGER NOT NULL,
 stage VARCHAR(30) NOT NULL CHECK(stage IN ('DEPARTMENT_HEAD','APPROVING_AUTHORITY','HR_CERTIFICATION')),
 facts JSONB NOT NULL CHECK(jsonb_typeof(facts)='object'),
 FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision),
 UNIQUE(application_id,revision,stage)
);
CREATE FUNCTION capture_form6_prospective_facts() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE f JSONB; b JSONB; a leave_applications; stage_name TEXT;
BEGIN
 stage_name:=CASE TG_TABLE_NAME WHEN 'leave_head_actions' THEN 'DEPARTMENT_HEAD' WHEN 'leave_authority_decisions' THEN 'APPROVING_AUTHORITY' ELSE 'HR_CERTIFICATION' END;
 SELECT * INTO a FROM leave_applications WHERE id=NEW.application_id;
 f:=jsonb_build_object('authority',(SELECT to_jsonb(c) FROM form6_authority_configuration c WHERE user_id=NEW.actor_id),
  'authorityType',(SELECT authority_type FROM leave_application_routes WHERE id=NEW.route_id),
  'actorId',NEW.actor_id,'routeId',NEW.route_id,'signedAt',NEW.signed_at);
 IF stage_name='HR_CERTIFICATION' THEN
  SELECT jsonb_object_agg(code,jsonb_build_object('known',account_id IS NOT NULL,'accountId',account_id,
    'before',CASE WHEN account_id IS NULL THEN NULL WHEN code=a.leave_code_snapshot THEN NEW.balance_before ELSE balance END,
    'charge',CASE WHEN account_id IS NULL THEN NULL WHEN code=a.leave_code_snapshot THEN NEW.certified_charge ELSE 0::numeric END,
    'after',CASE WHEN account_id IS NULL THEN NULL WHEN code=a.leave_code_snapshot THEN NEW.balance_after ELSE balance END)) INTO b
  FROM (SELECT t.code,ac.id account_id,(SELECT sum(CASE WHEN transaction_type IN ('DEDUCTION','ADJUSTMENT_DEBIT') THEN -amount ELSE amount END)
    FROM leave_transactions WHERE leave_account_id=ac.id AND effective_date<=NEW.effective_date) balance
    FROM leave_types t LEFT JOIN leave_accounts ac ON ac.leave_type_id=t.id AND ac.employee_id=a.employee_id AND ac.opening_as_of<=NEW.effective_date
    WHERE t.code IN ('VL','SL')) balances;
  f:=f||jsonb_build_object('agency',(SELECT to_jsonb(c) FROM form6_agency_configuration c WHERE id=1),
   'balances',b,'chargedAccount',a.leave_code_snapshot,'effectiveDate',NEW.effective_date);
 END IF;
 INSERT INTO leave_form6_prospective_facts VALUES(NEW.id,NEW.application_id,NEW.revision,stage_name,f);
 RETURN NEW;
END $$;
CREATE TRIGGER form6_head_capture AFTER INSERT ON leave_head_actions FOR EACH ROW EXECUTE FUNCTION capture_form6_prospective_facts();
CREATE TRIGGER form6_authority_capture AFTER INSERT ON leave_authority_decisions FOR EACH ROW EXECUTE FUNCTION capture_form6_prospective_facts();
CREATE TRIGGER form6_hr_capture AFTER INSERT ON leave_hr_certifications FOR EACH ROW EXECUTE FUNCTION capture_form6_prospective_facts();
CREATE TRIGGER form6_facts_immutable BEFORE UPDATE OR DELETE ON leave_form6_prospective_facts FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER form6_facts_no_truncate BEFORE TRUNCATE ON leave_form6_prospective_facts FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();

CREATE FUNCTION guard_form6_snapshot_insert() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF pg_trigger_depth()<2 THEN RAISE EXCEPTION 'Prospective facts require an atomic signing action' USING ERRCODE='23514'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER form6_facts_insert BEFORE INSERT ON leave_form6_prospective_facts FOR EACH ROW EXECUTE FUNCTION guard_form6_snapshot_insert();
CREATE TABLE leave_supporting_manifests (
 application_id UUID NOT NULL,
 revision INTEGER NOT NULL,
 facts JSONB NOT NULL CHECK(jsonb_typeof(facts)='object'),
 PRIMARY KEY(application_id,revision),
 FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision)
);
CREATE FUNCTION capture_supporting_manifest() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE f JSONB; actual JSONB;
BEGIN
 SELECT review_snapshot->'supporting' INTO f FROM leave_signing_challenges WHERE id=NEW.challenge_id;
 f:=coalesce(f,'{"required":[],"documents":[]}'::jsonb);
 SELECT coalesce(jsonb_agg(jsonb_build_object('id',d.id,'category',d.category,'sha256',d.sha256,'filename',d.filename) ORDER BY d.id),'[]'::jsonb)
 INTO actual FROM leave_supporting_documents d WHERE application_id=NEW.application_id AND revision=NEW.revision
 AND NOT EXISTS(SELECT 1 FROM leave_supporting_documents n WHERE n.supersedes=d.id);
 IF f->'documents' IS DISTINCT FROM actual OR EXISTS(SELECT 1 FROM jsonb_array_elements_text(f->'required') r(category)
 WHERE NOT EXISTS(SELECT 1 FROM jsonb_array_elements(actual) d WHERE d->>'category'=r.category)) THEN
  RAISE EXCEPTION 'Supporting evidence differs from signed review or is missing' USING ERRCODE='23514';
 END IF;
 INSERT INTO leave_supporting_manifests VALUES(NEW.application_id,NEW.revision,f);
 RETURN NEW;
END $$;
CREATE TRIGGER supporting_manifest_capture AFTER INSERT ON leave_applicant_signatures FOR EACH ROW EXECUTE FUNCTION capture_supporting_manifest();
CREATE TRIGGER supporting_manifest_insert BEFORE INSERT ON leave_supporting_manifests FOR EACH ROW EXECUTE FUNCTION guard_form6_snapshot_insert();
CREATE TRIGGER supporting_manifest_immutable BEFORE UPDATE OR DELETE ON leave_supporting_manifests FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER supporting_manifest_no_truncate BEFORE TRUNCATE ON leave_supporting_manifests FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE FUNCTION require_accepted_supporting_evidence() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM leave_supporting_documents d LEFT JOIN leave_supporting_reviews r ON r.document_id=d.id
  WHERE d.application_id=NEW.application_id AND d.revision=NEW.revision
  AND NOT EXISTS(SELECT 1 FROM leave_supporting_documents n WHERE n.supersedes=d.id)
  AND r.decision IS DISTINCT FROM 'ACCEPTED') THEN
  RAISE EXCEPTION 'Finalization requires accepted supporting evidence' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER hr_supporting_accepted BEFORE INSERT ON leave_hr_certifications FOR EACH ROW EXECUTE FUNCTION require_accepted_supporting_evidence();

CREATE FUNCTION validate_form6_prospective_document() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.evidence->'prospective' IS DISTINCT FROM coalesce((SELECT jsonb_object_agg(stage,facts) FROM leave_form6_prospective_facts WHERE application_id=NEW.application_id AND revision=NEW.revision),'null'::jsonb)
 OR NEW.evidence->'supporting' IS DISTINCT FROM coalesce((SELECT facts FROM leave_supporting_manifests WHERE application_id=NEW.application_id AND revision=NEW.revision),'null'::jsonb)
 OR NEW.evidence->'supportingReviews' IS DISTINCT FROM coalesce((SELECT jsonb_agg(to_jsonb(r) ORDER BY r.document_id) FROM leave_supporting_reviews r JOIN leave_supporting_documents d ON d.id=r.document_id WHERE d.application_id=NEW.application_id AND d.revision=NEW.revision),'null'::jsonb) THEN
  RAISE EXCEPTION 'Form 6 prospective/document facts must match immutable evidence' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER form6_prospective_document_valid BEFORE INSERT ON leave_form6_documents FOR EACH ROW EXECUTE FUNCTION validate_form6_prospective_document();
