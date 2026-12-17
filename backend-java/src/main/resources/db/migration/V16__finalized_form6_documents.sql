CREATE TABLE leave_form6_documents (
 id UUID PRIMARY KEY,
 application_id UUID NOT NULL UNIQUE REFERENCES leave_applications(id),
 revision INTEGER NOT NULL,
 certification_id UUID NOT NULL UNIQUE REFERENCES leave_hr_certifications(id),
 document_type VARCHAR(30) NOT NULL CHECK(document_type='CSC_FORM_6'),
 document_version INTEGER NOT NULL CHECK(document_version=1),
 renderer_version VARCHAR(60) NOT NULL,
 generated_at TIMESTAMPTZ NOT NULL,
 generated_by UUID NOT NULL REFERENCES user_accounts(id),
 evidence JSONB NOT NULL CHECK(jsonb_typeof(evidence)='object'),
 evidence_sha256 VARCHAR(64) NOT NULL CHECK(evidence_sha256=encode(sha256(convert_to(evidence::text,'UTF8')),'hex')),
 content BYTEA NOT NULL CHECK(octet_length(content) BETWEEN 100 AND 10485760 AND substring(content FROM 1 FOR 5)=decode('255044462d','hex')),
 content_sha256 VARCHAR(64) NOT NULL CHECK(content_sha256=encode(sha256(content),'hex')),
 FOREIGN KEY(application_id,revision) REFERENCES leave_submission_revisions(application_id,revision)
);
CREATE FUNCTION validate_form6_document() RETURNS TRIGGER LANGUAGE plpgsql AS $$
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
  (SELECT to_jsonb(h)-'png' FROM leave_head_actions h WHERE application_id=NEW.application_id AND revision=NEW.revision)
 OR NEW.evidence->'authority' IS DISTINCT FROM
  (SELECT to_jsonb(d)-'png' FROM leave_authority_decisions d WHERE application_id=NEW.application_id AND revision=NEW.revision)
 OR NEW.evidence->'routes' IS DISTINCT FROM
  (SELECT jsonb_agg(to_jsonb(r) ORDER BY stage) FROM leave_application_routes r WHERE application_id=NEW.application_id AND revision=NEW.revision) THEN
  RAISE EXCEPTION 'Form 6 signature and routing evidence must match' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER form6_document_valid BEFORE INSERT ON leave_form6_documents FOR EACH ROW EXECUTE FUNCTION validate_form6_document();
CREATE TRIGGER form6_document_immutable BEFORE UPDATE OR DELETE ON leave_form6_documents
 FOR EACH ROW EXECUTE FUNCTION reject_foundation_history_mutation();
CREATE TRIGGER form6_document_no_truncate BEFORE TRUNCATE ON leave_form6_documents
 FOR EACH STATEMENT EXECUTE FUNCTION reject_foundation_history_mutation();
