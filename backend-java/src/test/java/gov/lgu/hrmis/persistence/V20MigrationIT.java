package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.account.OpeningBalanceForm;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.*;

// Old-schema fixtures use SQL, not the current JPA mapping; all PostgreSQL guards stay active.
@SpringBootTest(properties={"spring.flyway.target=19","spring.jpa.hibernate.ddl-auto=none"})
class V20MigrationIT extends SignedWorkflowIntegrationSupport {
 @Autowired Flyway flyway; @Autowired Form6PdfRenderer renderer; @Autowired Form6DocumentService documents;
 private List<String> originalRows(String table){
  String added=switch(table){case "leave_applications"->"ARRAY['direct_head_assignment_id','direct_head_version']";case "leave_authority_decisions","leave_authority_challenges"->"ARRAY['allocation_mode']";case "leave_hr_certifications"->"ARRAY['days_with_pay','days_without_pay']";default->"ARRAY[]::text[]";};
  return jdbc.queryForList("SELECT (to_jsonb(t)-"+added+")::text FROM "+table+" t ORDER BY (to_jsonb(t)-"+added+")::text",String.class);
 }
 private byte[] storePdf(UUID id)throws Exception{
  var e=fixtureJson.createObjectNode();e.set("submission",fixtureJson.readTree(jdbc.queryForObject("SELECT facts::text FROM leave_submission_revisions WHERE application_id=?",String.class,id)));
  var signatures=new HashMap<String,Object>();
  for(var entry:Map.of("applicant","leave_applicant_signatures","head","leave_head_actions","authority","leave_authority_decisions","hr","leave_hr_certifications").entrySet()){
   e.set(entry.getKey(),fixtureJson.readTree(jdbc.queryForObject("SELECT (to_jsonb(t)-'png')::text FROM "+entry.getValue()+" t WHERE application_id=?",String.class,id)));signatures.put(entry.getKey(),jdbc.queryForObject("SELECT png FROM "+entry.getValue()+" WHERE application_id=?",byte[].class,id));
  }
  e.set("routes",fixtureJson.readTree(jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(r) ORDER BY stage)::text FROM leave_application_routes r WHERE application_id=?",String.class,id)));
  e.set("prospective",fixtureJson.readTree(jdbc.queryForObject("SELECT jsonb_object_agg(stage,facts)::text FROM leave_form6_prospective_facts WHERE application_id=?",String.class,id)));
  e.set("supporting",fixtureJson.readTree(jdbc.queryForObject("SELECT facts::text FROM leave_supporting_manifests WHERE application_id=?",String.class,id)));
  String reviews=jdbc.queryForObject("SELECT jsonb_agg(to_jsonb(r) ORDER BY r.document_id)::text FROM leave_supporting_reviews r JOIN leave_supporting_documents d ON d.id=r.document_id WHERE d.application_id=?",String.class,id);
  e.set("supportingReviews",reviews==null?fixtureJson.nullNode():fixtureJson.readTree(reviews));
  byte[] bytes=renderer.render(e,signatures,clock.instant());
  jdbc.update("INSERT INTO leave_form6_documents VALUES(?,?,0,?,'CSC_FORM_6',1,'FICTIONAL_V19_FIXTURE',?,?,?::jsonb,encode(sha256(convert_to((?::jsonb)::text,'UTF8')),'hex'),?,?)",UUID.randomUUID(),id,UUID.fromString(e.path("hr").path("id").asText()),Timestamp.from(clock.instant()),applicant.getId(),e.toString(),e.toString(),bytes,SignatureImage.hash(bytes));return bytes;
 }
 @Test void populatedV19UpgradePreservesPaidVlSlEvidenceAndStoredPdfs()throws Exception{
  var opening=new OpeningBalanceForm();opening.setEmployeeId(employee.getId());opening.setLeaveTypeId(types.findByCode("SL").orElseThrow().getId());opening.setAmount(BigDecimal.TEN);opening.setEffectiveDate(DAY.minusDays(6));opening.setVerified(true);opening.setSource("FICTIONAL");opening.setReference(unique());as(hr,()->credits.initialize(opening));
  var oldPdfs=new LinkedHashMap<UUID,byte[]>();
  for(String code:List.of("VL","SL")){UUID id=legacy().approved(code,code.equals("VL")?DAY:DAY.plusDays(1));legacy().finish(id);oldPdfs.put(id,storePdf(id));}
  var before=new LinkedHashMap<String,List<String>>();
  for(String table:List.of("leave_applications","leave_submission_revisions","leave_signing_challenges","leave_applicant_signatures","leave_head_challenges","leave_head_actions","leave_authority_challenges","leave_authority_decisions","leave_hr_challenges","leave_hr_certifications","leave_application_routes","leave_application_events","leave_accounts","leave_transactions","leave_form6_documents","leave_form6_prospective_facts","leave_supporting_documents","leave_supporting_reviews","leave_supporting_manifests"))before.put(table,originalRows(table));
  var upgrade=Flyway.configure().configuration(flyway.getConfiguration()).target("20").load();upgrade.migrate();upgrade.validate();assertThat(upgrade.info().current().getVersion().toString()).isEqualTo("20");
  before.forEach((table,rows)->assertThat(originalRows(table)).as(table+" original columns and evidence unchanged").isEqualTo(rows));
  assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_supporting_reviews WHERE decision='ACCEPTED'",Integer.class)).isEqualTo(1);
  // Exercise the replacement deferred validators against old rows without updating history.
  new org.springframework.transaction.support.TransactionTemplate(transactions).executeWithoutResult(tx->{
   jdbc.execute("CREATE TEMP TABLE historical_validation_probe(id UUID,application_id UUID) ON COMMIT DROP");
   for(String function:List.of("verify_leave_submission","verify_authority_decision_state","verify_hr_finalization"))jdbc.execute("CREATE TRIGGER probe_"+function+" AFTER INSERT ON historical_validation_probe FOR EACH ROW EXECUTE FUNCTION "+function+"()");
   jdbc.update("INSERT INTO historical_validation_probe SELECT id,id FROM leave_applications WHERE status='FINALIZED'");
  });
  assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_authority_decisions WHERE allocation_mode<>'LEGACY'",Integer.class)).isZero();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_hr_certifications WHERE certified_charge<=0 OR transaction_id IS NULL OR days_without_pay IS NOT NULL",Integer.class)).isZero();
  for(var entry:oldPdfs.entrySet()){
   UUID id=entry.getKey();assertThat(as(applicant,()->applications.get(id).getStatus())).isEqualTo(ApplicationStatus.FINALIZED);
   assertThat(as(certifier,()->certification.certification(id)).get("transaction_id")).isNotNull();
   var pdf=as(applicant,()->documents.generate(id,false));assertThat(pdf.content()).isEqualTo(entry.getValue());assertThat(pdf.sha256()).isEqualTo(SignatureImage.hash(entry.getValue()));
  }
 }
}
