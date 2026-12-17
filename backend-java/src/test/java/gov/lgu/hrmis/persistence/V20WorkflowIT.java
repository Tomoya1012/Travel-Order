package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.account.*;
import gov.lgu.hrmis.leave.transaction.*;
import gov.lgu.hrmis.identity.entity.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@AutoConfigureMockMvc
class V20WorkflowIT extends SignedWorkflowIntegrationSupport {
 @Autowired Form6DocumentService pdfs;
 @Autowired SupportingDocumentService documents;
 @Autowired DepartmentHeadService heads;
 @Autowired MockMvc mvc;
 @Autowired org.flywaydb.core.Flyway flyway;
 ApplicationForm form(){var f=new ApplicationForm();f.setLeaveTypeId(types.findByCode("VL").orElseThrow().getId());f.setStartDate(DAY);f.setEndDate(DAY);f.setCommutation(Commutation.NOT_REQUESTED);f.setDetailKind(DetailKind.WITHIN_PHILIPPINES);f.setLocation("Fictional place");return f;}
 UUID draft(ApplicationForm f){return as(applicant,()->applications.save(null,f));}
 String pdfText(UUID id)throws Exception{try(var p=org.apache.pdfbox.Loader.loadPDF(as(applicant,()->pdfs.generate(id,false)).content())){return new org.apache.pdfbox.text.PDFTextStripper().getText(p);}}
 void ownHead(){jdbc.update("UPDATE signing_authorities SET active=false WHERE user_id=?",head.getId());userRoles.saveAndFlush(new UserRole(applicant,roles.findByCode(RoleCode.DEPARTMENT_HEAD).orElseThrow(),null));head=applicant;authority(AuthorityType.DEPARTMENT_HEAD,head);}
 @Test void freshV1ThroughV20Validates(){flyway.validate();assertThat(flyway.info().current().getVersion().toString()).isEqualTo("20");}
 @Test void ordinaryEmployeeCannotSkipHeadOrForgeDirectRoute(){
  UUID id=draft(form());
  assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET status='PENDING_APPROVING_AUTHORITY',version=version+1 WHERE id=?",id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  UUID assignment=jdbc.queryForObject("SELECT id FROM signing_authorities WHERE user_id=? AND active",UUID.class,head.getId());
  assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET status='PENDING_APPROVING_AUTHORITY',direct_head_assignment_id=?,direct_head_version=0,version=version+1 WHERE id=?",assignment,id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  assertThat(state(id)).isEqualTo("DRAFT");
 }
 @ParameterizedTest @ValueSource(booleans={true,false})
 void databaseRejectsInconsistentPayAndPosting(boolean unpaid){
  UUID id=approved();finish(id);
  String invalid=unpaid?"transaction_id,0,balance_before,0,1":"NULL,certified_charge,balance_after,days_with_pay,days_without_pay";
  assertThatThrownBy(()->jdbc.update("INSERT INTO leave_hr_certifications(id,application_id,revision,challenge_id,route_id,actor_id,calculation,balance_before,effective_date,signed_at,png,sha256,width,height,transaction_id,certified_charge,balance_after,days_with_pay,days_without_pay) SELECT ?,application_id,revision,challenge_id,route_id,actor_id,calculation,balance_before,effective_date,signed_at,png,sha256,width,height,"+invalid+" FROM leave_hr_certifications WHERE application_id=?",UUID.randomUUID(),id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class).hasMessageContaining("certified_pay_pair");
 }
 @Test void paidCertificationDerivesAllocationAndPostsOnce()throws Exception{
  UUID id=approved();finish(id);var c=jdbc.queryForMap("SELECT * FROM leave_hr_certifications WHERE application_id=?",id);
  assertThat((BigDecimal)c.get("days_with_pay")).isEqualByComparingTo("1");assertThat((BigDecimal)c.get("days_without_pay")).isZero();assertThat((BigDecimal)c.get("balance_after")).isEqualByComparingTo("14.250");
  assertThatThrownBy(()->finish(id)).isInstanceOf(gov.lgu.hrmis.organization.MasterDataConflictException.class);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_transactions WHERE source='HR_FINALIZATION' AND reference=?",Integer.class,id.toString())).isEqualTo(1);
  assertThat(pdfText(id)).containsPattern("\\b1(?:\\.0+)? days with pay").containsPattern("\\b0(?:\\.0+)? days without pay");
 }
 @Test void insufficientBalanceFinalizesEntirelyUnpaidWithNoPosting()throws Exception{
  UUID id=approved();var account=jdbc.queryForObject("SELECT id FROM leave_accounts WHERE employee_id=?",UUID.class,employee.getId());
  var adjustment=new AdjustmentForm();adjustment.setAmount(new BigDecimal("15"));adjustment.setEffectiveDate(DAY);adjustment.setReference(unique());adjustment.setRemarks("Fictional verified reduction");adjustment.setType(TransactionType.ADJUSTMENT_DEBIT);
  as(hr,()->credits.adjust(account,adjustment));
  var review=as(certifier,()->certification.preview(id));assertThat(review.ready()).isTrue();assertThat(review.allocation().daysWithoutPay()).isEqualByComparingTo("1");
  finish(id);var c=jdbc.queryForMap("SELECT * FROM leave_hr_certifications WHERE application_id=?",id);
  assertThat(c.get("transaction_id")).isNull();assertThat((BigDecimal)c.get("certified_charge")).isZero();assertThat((BigDecimal)c.get("balance_after")).isEqualByComparingTo("0.250");
  assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_transactions WHERE source='HR_FINALIZATION' AND reference=?",Integer.class,id.toString())).isZero();
  assertThatThrownBy(()->finish(id)).isInstanceOf(gov.lgu.hrmis.organization.MasterDataConflictException.class);
  assertThat(pdfText(id)).containsPattern("\\b0(?:\\.0+)? days with pay").containsPattern("\\b1(?:\\.0+)? days without pay");
 }
 @Test void headOwnLeaveSkipsRecommendationAndPreservesPdf()throws Exception{
  ownHead();UUID id=submitted();assertThat(state(id)).isEqualTo("PENDING_APPROVING_AUTHORITY");assertThat(count("leave_head_actions",id)).isZero();
  assertThatThrownBy(()->as(head,()->heads.get(id))).isInstanceOf(gov.lgu.hrmis.organization.MasterDataNotFoundException.class);
  var action=new HeadActionForm();action.setVersion(as(applicant,()->applications.get(id).getVersion()));action.setDecision(HeadDecision.FOR_APPROVAL);
  assertThatThrownBy(()->as(head,()->headSigning.prepare(id,action))).isInstanceOf(gov.lgu.hrmis.organization.MasterDataNotFoundException.class);
  var decision=new AuthorityDecisionForm();decision.setVersion(action.getVersion());decision.setDecision(AuthorityDecision.APPROVE);
  assertThatThrownBy(()->as(applicant,()->authoritySigning.prepare(id,decision))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  mvc.perform(get("/approving-authority/leave/{id}",id).with(user(principal(mayor)))).andExpect(status().isOk());
  decide(id,AuthorityDecision.APPROVE);finish(id);assertThat(pdfText(id)).contains("Not applicable: applicant is Department Head");
  var pdf=as(applicant,()->pdfs.read(id,false));jdbc.update("UPDATE signing_authorities SET active=false WHERE user_id=?",head.getId());
  assertThat(as(applicant,()->pdfs.generate(id,false)).content()).isEqualTo(pdf.content());assertThat(as(applicant,()->pdfs.generate(id,false)).sha256()).isEqualTo(pdf.sha256());
 }
 @Test void mayorOwnLeaveFailsClosed(){userRoles.saveAndFlush(new UserRole(applicant,roles.findByCode(RoleCode.MAYOR).orElseThrow(),null));UUID id=draft(form());assertThatThrownBy(()->resubmit(id)).hasMessageContaining("configuration changed");assertThat(state(id)).isEqualTo("DRAFT");}
 @ParameterizedTest @ValueSource(strings={"daysWithPay","daysWithoutPay","otherParticulars"})
 void forgedMayorAllocationRejected(String field)throws Exception{UUID id=routed();mvc.perform(post("/approving-authority/leave/{id}/sign",id).with(user(principal(mayor))).with(csrf()).param("version",as(applicant,()->applications.get(id).getVersion()).toString()).param("decision","APPROVE").param(field,"1")).andExpect(status().isBadRequest());assertThat(count("leave_authority_challenges",id)).isZero();}
 @ParameterizedTest @ValueSource(strings={"abroad","commutation"})
 void signedOptionsReachForm6(String option)throws Exception{var f=form();if(option.equals("abroad"))f.setDetailKind(DetailKind.ABROAD);else f.setCommutation(Commutation.REQUESTED);UUID id=draft(f);resubmit(id);recommend(id,HeadDecision.FOR_APPROVAL);decide(id,AuthorityDecision.APPROVE);finish(id);assertThat(pdfText(id)).contains(option.equals("abroad")?"detail_kind: ABROAD":"commutation: REQUESTED");}
 @Test void abroadRequiresPlace(){var f=form();f.setDetailKind(DetailKind.ABROAD);f.setLocation(" ");UUID id=draft(f);assertThatThrownBy(()->resubmit(id)).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class).hasMessageContaining("location");}
 @ParameterizedTest @ValueSource(strings={"MEDICAL_CERTIFICATE","AFFIDAVIT"})
 void sickLeaveEvidenceIsReviewedAndBoundToPdf(String category)throws Exception{
  var opening=new OpeningBalanceForm();opening.setEmployeeId(employee.getId());opening.setLeaveTypeId(types.findByCode("SL").orElseThrow().getId());opening.setAmount(BigDecimal.TEN);opening.setEffectiveDate(DAY.minusDays(6));opening.setVerified(true);opening.setSource("FICTIONAL");opening.setReference(unique());as(hr,()->credits.initialize(opening));
  var f=form();f.setLeaveTypeId(opening.getLeaveTypeId());f.setDetailKind(DetailKind.OUT_PATIENT);f.setLocation(null);f.setIllness("Fictional illness");UUID id=draft(f);
  UUID doc=as(applicant,()->documents.upload(id,UUID.randomUUID(),0,category,null,png(),"fictional.png","image/png"));resubmit(id);recommend(id,HeadDecision.FOR_APPROVAL);decide(id,AuthorityDecision.APPROVE);
  assertThatThrownBy(()->finish(id)).isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class);
  as(certifier,()->{documents.review(id,doc,"ACCEPTED","Fictional verification");return null;});finish(id);assertThat(pdfText(id)).contains(category,doc.toString());
 }
 @Test void twoOfficesRouteToOwnConfiguredHeadsAndKeepHistory(){UUID first=submitted();UUID originalHead=head.getId();var before=jdbc.queryForList("SELECT to_jsonb(r)::text FROM leave_application_routes r WHERE application_id=?",String.class,first);fixtures();signedWorkflowFixtures();UUID second=submitted();assertThat(jdbc.queryForObject("SELECT approver_id FROM leave_application_routes WHERE application_id=?",UUID.class,first)).isEqualTo(originalHead);assertThat(jdbc.queryForObject("SELECT approver_id FROM leave_application_routes WHERE application_id=?",UUID.class,second)).isEqualTo(head.getId()).isNotEqualTo(originalHead);assertThatThrownBy(()->as(head,()->heads.get(first))).isInstanceOf(gov.lgu.hrmis.organization.MasterDataNotFoundException.class);jdbc.update("UPDATE signing_authorities SET active=false WHERE user_id=?",originalHead);assertThat(jdbc.queryForList("SELECT to_jsonb(r)::text FROM leave_application_routes r WHERE application_id=?",String.class,first)).isEqualTo(before);}
}
