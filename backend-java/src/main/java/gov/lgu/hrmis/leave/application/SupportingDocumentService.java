package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.security.FoundationActor;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional @PreAuthorize("hasAnyRole('EMPLOYEE','HR')")
public class SupportingDocumentService {
    private final LeaveApplicationService employee;private final HrCertificationService hr;
    private final LeaveApplicationRepository applications;private final FoundationActor actor;
    private final SupportingDocumentEvidence evidence;private final JdbcTemplate jdbc;private final Clock clock;private final AuditService audit;
    SupportingDocumentService(LeaveApplicationService employee,HrCertificationService hr,LeaveApplicationRepository applications,
        FoundationActor actor,SupportingDocumentEvidence evidence,JdbcTemplate jdbc,Clock clock,AuditService audit){
        this.employee=employee;this.hr=hr;this.applications=applications;this.actor=actor;this.evidence=evidence;this.jdbc=jdbc;this.clock=clock;this.audit=audit;
    }
    private LeaveApplication authorize(UUID id,boolean hrAccess){actor.require(hrAccess?RoleCode.HR:RoleCode.EMPLOYEE);return hrAccess?hr.get(id):employee.get(id);}
    public List<String> requirements(UUID id,boolean hrAccess){return evidence.required(authorize(id,hrAccess));}
    public List<Map<String,Object>> list(UUID id,boolean hrAccess){
        authorize(id,hrAccess);
        return jdbc.queryForList("""
            SELECT d.id,d.revision,d.category,d.filename,d.mime,d.byte_size,d.sha256,d.uploaded_at,d.uploaded_by,
             coalesce(r.decision,'PENDING') review_status,r.reviewer,r.reviewed_at,r.remarks,
             EXISTS(SELECT 1 FROM leave_supporting_documents n WHERE n.supersedes=d.id) replaced
            FROM leave_supporting_documents d LEFT JOIN leave_supporting_reviews r ON r.document_id=d.id
            WHERE d.application_id=? ORDER BY d.revision,d.uploaded_at,d.id
            """,id);
    }
    @PreAuthorize("hasRole('EMPLOYEE')")
    public UUID upload(UUID id,UUID requestId,long version,String category,UUID supersedes,byte[] content,String filename,String mime){
        UUID user=actor.require(RoleCode.EMPLOYEE);employee.get(id);
        var a=applications.lockById(id).orElseThrow(HrCertificationService::missing);
        if(requestId==null)throw new FoundationValidationException("Upload request identifier is required.");
        try{SupportingDocumentEvidence.Category.valueOf(category);}catch(RuntimeException ex){throw new FoundationValidationException("Choose a supported document category.");}
        var file=SupportingFile.validate(content,filename,mime);
        var old=jdbc.queryForList("SELECT * FROM leave_supporting_documents WHERE id=?",requestId);
        if(!old.isEmpty()){
            var d=old.getFirst();if(id.equals(d.get("application_id"))&&user.equals(d.get("uploaded_by"))&&category.equals(d.get("category"))
                &&file.hash().equals(d.get("sha256"))&&file.filename().equals(d.get("filename"))&&file.mime().equals(d.get("mime"))&&Objects.equals(supersedes,d.get("supersedes")))return requestId;
            throw new MasterDataConflictException("Upload request already used. Reload before uploading.");
        }
        LeaveApplicationService.editable(a,version,true);
        if(jdbc.queryForObject("SELECT count(*) FROM leave_supporting_documents WHERE application_id=? AND revision=?",Integer.class,id,SupportingDocumentEvidence.intakeRevision(a))>=10)
            throw new FoundationValidationException("At most 10 uploads, including replacements, are allowed per revision.");
        if(supersedes!=null&&!evidence.active(id,SupportingDocumentEvidence.intakeRevision(a)).stream().anyMatch(d->supersedes.equals(d.get("id"))&&category.equals(d.get("category"))))
            throw new FoundationValidationException("Replace only an active document of the same category and editable revision.");
        jdbc.update("""
            INSERT INTO leave_supporting_documents(id,application_id,revision,category,filename,mime,validation,content,byte_size,sha256,uploaded_at,uploaded_by,supersedes)
            VALUES(?,?,?,?,?,?,'SIGNATURE_AND_CONTENT_VALIDATED',?,?,?,?,?,?)
            """,requestId,id,SupportingDocumentEvidence.intakeRevision(a),category,file.filename(),file.mime(),file.bytes(),file.bytes().length,file.hash(),Timestamp.from(clock.instant()),user,supersedes);
        audit.record(user,"LEAVE_APPLICATION",id,"SUPPORTING_DOCUMENT_UPLOADED",null,Map.of("documentId",requestId,"sha256",file.hash()));return requestId;
    }
    @PreAuthorize("hasRole('HR')")
    public void review(UUID id,UUID document,String decision,String remarks){
        UUID user=actor.require(RoleCode.HR);hr.get(id);var a=applications.lockById(id).orElseThrow(HrCertificationService::missing);hr.get(id);
        if(a.status!=ApplicationStatus.PENDING_HR_CERTIFICATION)throw new MasterDataConflictException("Only pending HR evidence can be reviewed.");
        if(!Set.of("ACCEPTED","REJECTED").contains(decision)||remarks==null||remarks.isBlank()||remarks.strip().length()>1000)throw new FoundationValidationException("Select accept/reject and give a review reason of at most 1000 characters.");
        var d=evidence.active(id,a.revision).stream().filter(v->document.equals(v.get("id"))).findFirst().orElseThrow(HrCertificationService::missing);
        if(!"PENDING".equals(d.get("review_status"))){
            if(decision.equals(d.get("review_status"))&&user.equals(d.get("reviewer"))&&remarks.strip().equals(d.get("remarks")))return;
            throw new MasterDataConflictException("A review decision is already recorded and cannot be changed.");
        }
        var route=hr.route(a,user);hr.eligible(route);
        jdbc.update("INSERT INTO leave_supporting_reviews(document_id,decision,reviewer,reviewed_at,remarks,route_id) VALUES(?,?,?,?,?,?)",document,decision,user,Timestamp.from(clock.instant()),remarks.strip(),route.get("id"));
        audit.record(user,"LEAVE_APPLICATION",id,"SUPPORTING_DOCUMENT_REVIEWED",null,Map.of("documentId",document,"decision",decision));
    }
    public Download download(UUID id,UUID document,boolean hrAccess){
        authorize(id,hrAccess);
        return jdbc.query("SELECT filename,mime,content FROM leave_supporting_documents WHERE id=? AND application_id=?",
            (r,n)->new Download(r.getString(1),r.getString(2),r.getBytes(3)),document,id).stream().findFirst().orElseThrow(HrCertificationService::missing);
    }
    public record Download(String filename,String mime,byte[] content){}
}
