package gov.lgu.hrmis.leave.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import gov.lgu.hrmis.security.FoundationActor;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Current records authorize access only; PDF values come exclusively from immutable evidence. */
@Service @PreAuthorize("hasAnyRole('EMPLOYEE','HR')") @Transactional
public class Form6DocumentService {
    private final LeaveApplicationService employee;
    private final HrCertificationService hr;
    private final FoundationActor actor;
    private final LeaveApplicationRepository applications;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Form6PdfRenderer renderer;
    private final AuditService audit;
    private final Clock clock;
    public Form6DocumentService(LeaveApplicationService employee,HrCertificationService hr,FoundationActor actor,
            LeaveApplicationRepository applications,JdbcTemplate jdbc,ObjectMapper json,Form6PdfRenderer renderer,AuditService audit,Clock clock) {
        this.employee=employee;this.hr=hr;this.actor=actor;this.applications=applications;this.jdbc=jdbc;
        this.json=json;this.renderer=renderer;this.audit=audit;this.clock=clock;
    }
    private LeaveApplication authorize(UUID id,boolean hrAccess) {
        actor.require(hrAccess?RoleCode.HR:RoleCode.EMPLOYEE);
        var a=hrAccess?hr.get(id):employee.get(id);
        if(a.getStatus()!=ApplicationStatus.FINALIZED)throw new MasterDataConflictException("Form 6 is available only after finalization.");
        return a;
    }
    public Optional<Document> find(UUID id,boolean hrAccess) {
        authorize(id,hrAccess);return stored(id);
    }
    public Document read(UUID id,boolean hrAccess) {
        authorize(id,hrAccess);
        return stored(id).orElseThrow(()->new MasterDataNotFoundException("Generate the finalized Form 6 first."));
    }
    public Document generate(UUID id,boolean hrAccess) {
        authorize(id,hrAccess);
        applications.lockById(id).orElseThrow(()->new MasterDataNotFoundException("Application not found."));
        var existing=stored(id);if(existing.isPresent())return existing.get();
        String evidence=jdbc.queryForObject("""
            SELECT jsonb_build_object('submission',s.facts,'applicant',to_jsonb(p)-'png',
             'head',to_jsonb(d)-'png','authority',to_jsonb(e)-'png','hr',to_jsonb(h)-'png',
             'prospective',(SELECT jsonb_object_agg(stage,facts) FROM leave_form6_prospective_facts WHERE application_id=s.application_id AND revision=s.revision),
             'supporting',(SELECT facts FROM leave_supporting_manifests WHERE application_id=s.application_id AND revision=s.revision),
             'supportingReviews',(SELECT jsonb_agg(to_jsonb(r) ORDER BY r.document_id) FROM leave_supporting_reviews r JOIN leave_supporting_documents d ON d.id=r.document_id WHERE d.application_id=s.application_id AND d.revision=s.revision),
             'routes',(SELECT jsonb_agg(to_jsonb(r) ORDER BY stage) FROM leave_application_routes r
                       WHERE r.application_id=s.application_id AND r.revision=s.revision))::text
            FROM leave_submission_revisions s JOIN leave_hr_certifications h ON h.application_id=s.application_id AND h.revision=s.revision
            JOIN leave_applicant_signatures p ON p.application_id=s.application_id AND p.revision=s.revision
            LEFT JOIN leave_head_actions d ON d.application_id=s.application_id AND d.revision=s.revision
            JOIN leave_authority_decisions e ON e.application_id=s.application_id AND e.revision=s.revision
            WHERE s.application_id=?
            """,String.class,id);
        JsonNode facts;
        try{facts=json.readTree(evidence);}catch(java.io.IOException ex){throw new IllegalStateException("Stored Form 6 evidence is unreadable.",ex);}
        var signatures=jdbc.queryForMap("""
            SELECT p.png AS applicant,d.png AS head,e.png AS authority,h.png AS hr
            FROM leave_hr_certifications h
            JOIN leave_applicant_signatures p ON p.application_id=h.application_id AND p.revision=h.revision
            LEFT JOIN leave_head_actions d ON d.application_id=h.application_id AND d.revision=h.revision
            JOIN leave_authority_decisions e ON e.application_id=h.application_id AND e.revision=h.revision
            WHERE h.application_id=?
            """,id);
        var now=clock.instant();byte[] content=renderer.render(facts,signatures,now);
        UUID document=UUID.randomUUID(),user=actor.require(hrAccess?RoleCode.HR:RoleCode.EMPLOYEE);
        String hash=SignatureImage.hash(content);
        jdbc.update("""
            INSERT INTO leave_form6_documents(id,application_id,revision,certification_id,document_type,document_version,
             renderer_version,generated_at,generated_by,evidence,evidence_sha256,content,content_sha256)
            VALUES(?,?,?,?,'CSC_FORM_6',1,?,?,?,?::jsonb,encode(sha256(convert_to((?::jsonb)::text,'UTF8')),'hex'),?,?)
            """,document,id,facts.path("hr").path("revision").asInt(),UUID.fromString(facts.path("hr").path("id").asText()),
            Form6PdfRenderer.VERSION,Timestamp.from(now),user,evidence,evidence,content,hash);
        audit.record(user,"LEAVE_APPLICATION",id,"FORM6_GENERATED",null,Map.of("documentId",document,"sha256",hash,"version",1));
        return stored(id).orElseThrow();
    }
    private Optional<Document> stored(UUID id) {
        return jdbc.query("SELECT id,application_id,revision,generated_at,content_sha256,content FROM leave_form6_documents WHERE application_id=?",
            (r,n)->new Document(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getInt(3),r.getTimestamp(4).toInstant(),r.getString(5),r.getBytes(6)),id).stream().findFirst();
    }
    public record Document(UUID id,UUID applicationId,int revision,Instant generatedAt,String sha256,byte[] content) {
        public Document{content=content.clone();}
        @Override public byte[] content(){return content.clone();}
    }
}
