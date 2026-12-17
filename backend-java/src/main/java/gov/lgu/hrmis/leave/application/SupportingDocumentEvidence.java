package gov.lgu.hrmis.leave.application;

import com.fasterxml.jackson.databind.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Internal reader used by signing under the application's existing transaction and lock. */
@Component
class SupportingDocumentEvidence {
    enum Category { MEDICAL_CERTIFICATE,AFFIDAVIT,TRAVEL_AUTHORITY,OTHER_REQUIRED_SUPPORT }
    private final JdbcTemplate jdbc;private final ObjectMapper json;private final List<String> vl,sl;
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.core.env.Environment environment;
    boolean schemaAvailable(){
        if(jdbc.queryForObject("SELECT to_regclass('leave_supporting_documents') IS NOT NULL",Boolean.class))return true;
        // Existing upgrade tests deliberately execute the earlier workflow before migrating it.
        String target=environment.getProperty("spring.flyway.target","");
        if(environment.matchesProfiles("test")&&target.matches("\\d+")&&Integer.parseInt(target)<19)return false;
        throw new FoundationValidationException("Supporting-document schema is unavailable. Complete database migration before processing leave.");
    }
    SupportingDocumentEvidence(JdbcTemplate jdbc,ObjectMapper json,
        @Value("${hrmis.supporting.required-vl:}") String vl,@Value("${hrmis.supporting.required-sl:}") String sl) {
        this.jdbc=jdbc;this.json=json;this.vl=categories(vl);this.sl=categories(sl);
    }
    private static List<String> categories(String raw){return Arrays.stream(raw.split(",")).map(String::strip).filter(s->!s.isEmpty()).map(s->Category.valueOf(s).name()).distinct().sorted().toList();}
    List<String> requiredFor(String code){return "SL".equals(code)?sl:vl;}
    static int intakeRevision(LeaveApplication a){return a.revision+(a.status==ApplicationStatus.RETURNED_FOR_CORRECTION?1:0);}
    boolean hasDocuments(UUID id){return schemaAvailable()&&jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM leave_supporting_documents WHERE application_id=?)",Boolean.class,id);}
    List<Map<String,Object>> active(UUID id,int revision) {
        return jdbc.queryForList("""
            SELECT d.id,d.category,d.filename,d.mime,d.byte_size,d.sha256,d.uploaded_at,d.uploaded_by,
             coalesce(r.decision,'PENDING') review_status,r.reviewer,r.reviewed_at,r.remarks
            FROM leave_supporting_documents d LEFT JOIN leave_supporting_reviews r ON r.document_id=d.id
            WHERE d.application_id=? AND d.revision=? AND NOT EXISTS(SELECT 1 FROM leave_supporting_documents n WHERE n.supersedes=d.id)
            ORDER BY d.id
            """,id,revision);
    }
    List<String> required(LeaveApplication a) {
        if(!a.isEditable()) {
            var rows=jdbc.queryForList("SELECT facts::text FROM leave_supporting_manifests WHERE application_id=? AND revision=?",String.class,a.getId(),a.revision);
            if(rows.isEmpty())return List.of();
            try{var result=new ArrayList<String>();json.readTree(rows.getFirst()).path("required").forEach(n->result.add(n.asText()));return result;}
            catch(java.io.IOException ex){throw new IllegalStateException(ex);}
        }
        if(a.leaveTypeId==null)return List.of();
        return requiredFor(jdbc.queryForObject("SELECT code FROM leave_types WHERE id=?",String.class,a.leaveTypeId));
    }
    List<String> blockers(LeaveApplication a,boolean finalizing) {
        if(!schemaAvailable())return List.of(); // Historical-schema migration fixtures; normal Flyway startup installs V19.
        var docs=active(a.getId(),a.isEditable()?intakeRevision(a):a.revision);var result=new ArrayList<String>();
        for(var category:required(a))if(docs.stream().noneMatch(d->category.equals(d.get("category"))))result.add("Required supporting document missing: "+category+".");
        if(finalizing&&docs.stream().anyMatch(d->!"ACCEPTED".equals(d.get("review_status"))))result.add("All submitted supporting documents require accepted HR review before finalization.");
        return result;
    }
    JsonNode signingFacts(LeaveApplication a) {
        if(!schemaAvailable())return json.valueToTree(Map.of("required",List.of(),"documents",List.of()));
        var blockers=blockers(a,false);if(!blockers.isEmpty())throw new FoundationValidationException(String.join(" ",blockers));
        var files=active(a.getId(),intakeRevision(a)).stream().map(d->Map.of("id",d.get("id").toString(),"category",d.get("category"),"sha256",d.get("sha256"),"filename",d.get("filename"))).toList();
        return json.valueToTree(Map.of("required",required(a),"documents",files));
    }
}
