package gov.lgu.hrmis.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.calculation.*;
import gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999;
import gov.lgu.hrmis.identity.entity.UserAccount;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Historical V17–V19 SQL contract. Every stage commits with all integrity triggers enabled.
 * This keeps migration fixtures independent of the current application's JPA schema/writers. */
final class LegacyPaidWorkflowFixture {
 private final SignedWorkflowIntegrationSupport f; private final JdbcTemplate db;
 private final ObjectMapper json; private final LeaveCalculationService calculator;
 LegacyPaidWorkflowFixture(SignedWorkflowIntegrationSupport f,ObjectMapper json,LeaveCalculationService calculator){this.f=f;this.db=f.jdbc;this.json=json;this.calculator=calculator;}
 private Timestamp now(){return Timestamp.from(f.clock.instant());}
 private Timestamp expiry(){return Timestamp.from(f.clock.instant().plusSeconds(600));}
 private void tx(Runnable action){new TransactionTemplate(f.transactions).executeWithoutResult(status->action.run());}
 private String text(Object value){try{return json.writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException(ex);}}
 private DeductionPreview deduction(String code,LocalDate day){return f.as(f.certifier,()->calculator.deduction(f.employee.getId(),f.types.findByCode(code).orElseThrow().getId(),day,day,Map.of(),new DeductionContext(true,true,true),CscPolicy1999.VERSION));}
 private UUID route(UUID app,UserAccount user,String stage,String type){
  UUID id=UUID.randomUUID();db.update("""
   INSERT INTO leave_application_routes(id,application_id,revision,authority_assignment_id,approver_id,department_id,approver_name,authority_version,routed_at,stage,authority_type)
   SELECT ?,?,0,s.id,s.user_id,?,u.username,s.version,?,?,? FROM signing_authorities s JOIN user_accounts u ON u.id=s.user_id WHERE s.user_id=? AND s.authority_type=? AND s.active
   """,id,app,f.employee.getDepartment().getId(),now(),stage,type,user.getId(),type);return id;
 }
 private void event(UUID app,UserAccount user,UUID route,String stage,String action,String column,UUID evidence){db.update("INSERT INTO leave_application_events(application_id,revision,actor_id,occurred_at,stage,action,route_id,"+column+") VALUES(?,0,?,?,?,?,?,?)",app,user.getId(),now(),stage,action,route,evidence);}
 UUID approved(String code,LocalDate day){
  UUID id=UUID.randomUUID(),challenge=UUID.randomUUID(),signature=UUID.randomUUID();byte[] png=f.png();String hash=SignatureImage.hash(png);
  var calculated=deduction(code,day);UUID clearance=f.as(f.hr,()->f.readiness.applicable(f.employee.getId(),day,day));
  String preview=text(new ApplicationPreview(java.math.BigDecimal.ONE,calculated,clearance,List.of(),List.of()));
  tx(()->{
   db.update("INSERT INTO leave_applications(id,reference,employee_id,created_by,leave_type_id,start_date,end_date,detail_kind,location,illness,commutation) VALUES(?,?,?,?,?,?,?, ?,?,?,'NOT_REQUESTED')",id,"LA-"+id.toString().replace("-",""),f.employee.getId(),f.applicant.getId(),f.types.findByCode(code).orElseThrow().getId(),day,day,code.equals("SL")?"OUT_PATIENT":"WITHIN_PHILIPPINES",code.equals("VL")?"Fictional historical place":null,code.equals("SL")?"Fictional historical illness":null);
   String signingReview=preview;
   if(code.equals("SL")&&db.queryForObject("SELECT to_regclass('leave_supporting_documents') IS NOT NULL",Boolean.class)){
    UUID document=UUID.randomUUID();
    db.update("INSERT INTO leave_supporting_documents(id,application_id,revision,category,filename,mime,validation,content,byte_size,sha256,uploaded_at,uploaded_by) VALUES(?,?,0,'MEDICAL_CERTIFICATE','fictional.png','image/png','SIGNATURE_AND_CONTENT_VALIDATED',?,?,?,?,?)",document,id,png,png.length,hash,now(),f.applicant.getId());
    var review=json.valueToTree(new ApplicationPreview(java.math.BigDecimal.ONE,calculated,clearance,List.of(),List.of()));
    var supporting=((com.fasterxml.jackson.databind.node.ObjectNode)review).putObject("supporting");supporting.putArray("required");
    supporting.putArray("documents").addObject().put("id",document.toString()).put("category","MEDICAL_CERTIFICATE").put("sha256",hash).put("filename","fictional.png");signingReview=review.toString();
   }
   db.update("INSERT INTO leave_signing_challenges(id,application_id,actor_id,application_version,credentials_version,intent_hash,created_at,expires_at,review_snapshot) VALUES(?,?,?,0,0,?,?,?,?::jsonb)",challenge,id,f.applicant.getId(),SignatureImage.hash(signingReview.getBytes(java.nio.charset.StandardCharsets.UTF_8)),now(),expiry(),signingReview);
   db.update("""
    UPDATE leave_applications SET status='PENDING_DEPARTMENT_HEAD',version=1,submitted_at=?,filing_date=?,working_days=1,estimated_charge=1,calculation_snapshot=?::jsonb,clearance_id=?,employee_no_snapshot=?,first_name_snapshot='Fictional',last_name_snapshot='Example',department_id_snapshot=?,department_snapshot='Fictional department',position_snapshot='Fictional position',salary_snapshot=30000,leave_code_snapshot=?,leave_name_snapshot=? WHERE id=?
    """,now(),LocalDate.now(f.clock),preview,clearance,f.employee.getEmployeeNo(),f.employee.getDepartment().getId(),code,code.equals("SL")?"Sick Leave":"Vacation Leave",id);
   db.update("INSERT INTO leave_applicant_signatures(id,application_id,revision,challenge_id,signer_id,signed_at,action,png,sha256,width,height) VALUES(?,?,0,?,?,?,'APPLICANT_SUBMISSION',?,?,600,200)",signature,id,challenge,f.applicant.getId(),now(),png,hash);
   UUID r=route(id,f.head,"DEPARTMENT_HEAD","DEPARTMENT_HEAD");event(id,f.applicant,r,"DEPARTMENT_HEAD","SUBMITTED","applicant_signature_id",signature);event(id,f.applicant,r,"DEPARTMENT_HEAD","ROUTED_TO_DEPARTMENT_HEAD","applicant_signature_id",signature);
  });
  UUID headChallenge=UUID.randomUUID(),headAction=UUID.randomUUID();
  tx(()->{
   UUID r=db.queryForObject("SELECT id FROM leave_application_routes WHERE application_id=? AND stage='DEPARTMENT_HEAD'",UUID.class,id);
   db.update("INSERT INTO leave_head_challenges(id,application_id,revision,application_version,actor_id,credentials_version,action,created_at,expires_at) VALUES(?,?,0,1,?,0,'FOR_APPROVAL',?,?)",headChallenge,id,f.head.getId(),now(),expiry());
   db.update("INSERT INTO leave_head_actions(id,application_id,revision,challenge_id,route_id,actor_id,action,signed_at,png,sha256,width,height) VALUES(?,?,0,?,?,?,'FOR_APPROVAL',?,?,?,600,200)",headAction,id,headChallenge,r,f.head.getId(),now(),png,hash);
   event(id,f.head,r,"DEPARTMENT_HEAD","DEPARTMENT_HEAD_RECOMMENDED","head_action_id",headAction);
   UUID next=route(id,f.mayor,"APPROVING_AUTHORITY","MAYOR");event(id,f.head,next,"APPROVING_AUTHORITY","ROUTED_TO_APPROVING_AUTHORITY","head_action_id",headAction);
   db.update("UPDATE leave_applications SET status='PENDING_APPROVING_AUTHORITY',version=2 WHERE id=?",id);
  });
  tx(()->{
   UUID c=UUID.randomUUID(),e=UUID.randomUUID(),r=db.queryForObject("SELECT id FROM leave_application_routes WHERE application_id=? AND stage='APPROVING_AUTHORITY'",UUID.class,id);
   db.update("INSERT INTO leave_authority_challenges(id,application_id,revision,application_version,actor_id,credentials_version,action,days_with_pay,days_without_pay,created_at,expires_at) VALUES(?,?,0,2,?,0,'APPROVE',1,0,?,?)",c,id,f.mayor.getId(),now(),expiry());
   db.update("INSERT INTO leave_authority_decisions(id,application_id,revision,challenge_id,route_id,head_action_id,actor_id,authority_type,action,days_with_pay,days_without_pay,signed_at,png,sha256,width,height) VALUES(?,?,0,?,?,?,?,'MAYOR','APPROVE',1,0,?,?,?,600,200)",e,id,c,r,headAction,f.mayor.getId(),now(),png,hash);
   event(id,f.mayor,r,"APPROVING_AUTHORITY","APPROVING_AUTHORITY_APPROVED","authority_decision_id",e);
   UUID next=route(id,f.certifier,"HR_CERTIFICATION","HR_CERTIFIER");event(id,f.mayor,next,"HR_CERTIFICATION","ROUTED_TO_HR_CERTIFIER","authority_decision_id",e);
   db.update("UPDATE leave_applications SET status='PENDING_HR_CERTIFICATION',version=3 WHERE id=?",id);
  });return id;
 }
 void finish(UUID id){
  var a=db.queryForMap("SELECT leave_code_snapshot,start_date,clearance_id FROM leave_applications WHERE id=?",id);
  var d=deduction((String)a.get("leave_code_snapshot"),((java.sql.Date)a.get("start_date")).toLocalDate());
  var review=json.createObjectNode();review.set("deduction",json.valueToTree(d));review.put("clearanceId",a.get("clearance_id").toString());review.putArray("blockers");
  String snapshot=review.toString();byte[] png=f.png();
  tx(()->{
   UUID c=UUID.randomUUID(),e=UUID.randomUUID(),posting=UUID.randomUUID(),r=db.queryForObject("SELECT id FROM leave_application_routes WHERE application_id=? AND stage='HR_CERTIFICATION'",UUID.class,id);
   if(db.queryForObject("SELECT to_regclass('leave_supporting_documents') IS NOT NULL",Boolean.class))db.update("INSERT INTO leave_supporting_reviews(document_id,decision,reviewer,reviewed_at,remarks,route_id) SELECT id,'ACCEPTED',?,?,'Fictional historical verification',? FROM leave_supporting_documents WHERE application_id=?",f.certifier.getId(),now(),r,id);
   db.update("INSERT INTO leave_hr_challenges(id,application_id,revision,application_version,actor_id,credentials_version,calculation,calculation_hash,created_at,expires_at) VALUES(?,?,0,3,?,0,?::jsonb,?,?,?)",c,id,f.certifier.getId(),snapshot,SignatureImage.hash(snapshot.getBytes(java.nio.charset.StandardCharsets.UTF_8)),now(),expiry());
   db.update("INSERT INTO leave_transactions(id,leave_account_id,transaction_type,amount,effective_date,source,reference,created_by) VALUES(?,?,'DEDUCTION',1,?,'HR_FINALIZATION',?,?)",posting,d.balance().accountId(),LocalDate.now(f.clock),id.toString(),f.certifier.getId());
   db.update("INSERT INTO leave_hr_certifications(id,application_id,revision,challenge_id,route_id,actor_id,transaction_id,calculation,certified_charge,balance_before,balance_after,effective_date,signed_at,png,sha256,width,height) VALUES(?,?,0,?,?,?,?,?::jsonb,1,?,?,?,?,?,?,600,200)",e,id,c,r,f.certifier.getId(),posting,snapshot,d.balance().currentBalance(),d.projectedBalance(),LocalDate.now(f.clock),now(),png,SignatureImage.hash(png));
   event(id,f.certifier,r,"HR_CERTIFICATION","HR_CERTIFIED_FINALIZED","hr_certification_id",e);
   db.update("UPDATE leave_applications SET status='FINALIZED',version=4 WHERE id=?",id);
  });
 }
}
