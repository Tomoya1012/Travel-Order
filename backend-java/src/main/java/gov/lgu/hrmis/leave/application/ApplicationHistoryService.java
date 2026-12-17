package gov.lgu.hrmis.leave.application;
import java.util.*; import org.springframework.stereotype.Service; import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize; import org.springframework.transaction.annotation.*;
@Service @PreAuthorize("hasRole('EMPLOYEE')") @Transactional(readOnly=true)
public class ApplicationHistoryService {
 @org.springframework.beans.factory.annotation.Autowired private com.fasterxml.jackson.databind.ObjectMapper json;
 private final LeaveApplicationService applications; private final JdbcTemplate jdbc;
 public ApplicationHistoryService(LeaveApplicationService applications,JdbcTemplate jdbc){this.applications=applications;this.jdbc=jdbc;}
 public List<Map<String,Object>> events(UUID id){applications.get(id);return WorkflowHistory.events(jdbc,id);}
 public Map<String,Object> decision(UUID id){var a=applications.get(id);return WorkflowHistory.decision(jdbc,id,a.getRevision());}
 public Map<String,Object> certification(UUID id){applications.get(id);return WorkflowHistory.certification(jdbc,id);}
 public List<Map<String,Object>> route(UUID id){applications.get(id);return jdbc.queryForList("SELECT approver_name,routed_at,authority_type,revision FROM leave_application_routes WHERE application_id=? ORDER BY revision,routed_at,stage DESC",id);}
 public byte[] signature(UUID id){applications.get(id);var found=jdbc.query("SELECT png FROM leave_applicant_signatures WHERE application_id=? ORDER BY revision DESC",(r,n)->r.getBytes(1),id);if(found.isEmpty())throw new gov.lgu.hrmis.organization.MasterDataNotFoundException("Signature not found.");return found.getFirst();}
 public List<Map<String,Object>> revisions(UUID id){applications.get(id);return jdbc.queryForList("SELECT revision,facts->>'submitted_at' AS submitted_at FROM leave_submission_revisions WHERE application_id=? ORDER BY revision",id);}
 public Map<String,Object> revision(UUID id,int revision){
  applications.get(id);var rows=jdbc.queryForList("SELECT facts::text FROM leave_submission_revisions WHERE application_id=? AND revision=?",String.class,id,revision);
  if(rows.size()!=1)throw new gov.lgu.hrmis.organization.MasterDataNotFoundException("Submission not found.");
  try{return json.readValue(rows.getFirst(),new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){});}
  catch(java.io.IOException e){throw new IllegalStateException("Stored submission cannot be read.",e);}
 }
 public byte[] signature(UUID id,int revision){
  revision(id,revision);return jdbc.queryForObject("SELECT png FROM leave_applicant_signatures WHERE application_id=? AND revision=?",byte[].class,id,revision);
 }
}
