package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.account.OpeningBalanceForm;
import gov.lgu.hrmis.leave.transaction.*;
import gov.lgu.hrmis.identity.entity.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

@SpringBootTest(properties="hrmis.supporting.required-sl=MEDICAL_CERTIFICATE,AFFIDAVIT") @AutoConfigureMockMvc
class LeaveOptionCompletenessIT extends SignedWorkflowIntegrationSupport {
 @Autowired MockMvc mvc; @Autowired LeaveIntakeAvailability availability;
 @Autowired SupportingDocumentService documents; @Autowired Form6DocumentService pdfs;
 static Stream<Arguments> options(){return Arrays.stream(DetailKind.values()).flatMap(d->Arrays.stream(Commutation.values()).flatMap(c->Stream.of(true,false).map(p->Arguments.of(d,c,p))));}
 ApplicationForm form(DetailKind detail,Commutation commutation){var f=new ApplicationForm();f.setLeaveTypeId(types.findByCode(detail==DetailKind.ABROAD||detail==DetailKind.WITHIN_PHILIPPINES?"VL":"SL").orElseThrow().getId());f.setDetailKind(detail);f.setCommutation(commutation);f.setStartDate(DAY);f.setEndDate(DAY);if(detail==DetailKind.ABROAD||detail==DetailKind.WITHIN_PHILIPPINES)f.setLocation("Fictional location");else f.setIllness("Fictional condition");return f;}
 @ParameterizedTest @MethodSource("options")
 void everyVisibleOptionReachesSignedFinalizationAndForm6(DetailKind detail,Commutation commutation,boolean paid)throws Exception{
  var opening=new OpeningBalanceForm();opening.setEmployeeId(employee.getId());opening.setLeaveTypeId(types.findByCode("SL").orElseThrow().getId());opening.setAmount(new BigDecimal("15.250"));opening.setEffectiveDate(DAY.minusDays(6));opening.setVerified(true);opening.setSource("FICTIONAL");opening.setReference(unique());as(hr,()->credits.initialize(opening));
  var f=form(detail,commutation);boolean half=commutation==Commutation.REQUESTED;if(half){f.setPartialDate(DAY);f.setPartialFraction(new BigDecimal("0.500"));}
  if(!paid){var account=jdbc.queryForObject("SELECT id FROM leave_accounts WHERE employee_id=? AND leave_type_id=?",UUID.class,employee.getId(),f.getLeaveTypeId());var adjust=new AdjustmentForm();adjust.setType(TransactionType.ADJUSTMENT_DEBIT);adjust.setAmount(new BigDecimal("15.250"));adjust.setEffectiveDate(DAY);adjust.setReference(unique());adjust.setRemarks("Fictional zero balance");as(hr,()->credits.adjust(account,adjust));}
  var visible=as(applicant,()->applications.availableTypes());assertThat(visible).extracting(LeaveApplicationService.LeaveTypeOption::code).containsExactlyInAnyOrder("VL","SL");assertThat(visible).anyMatch(t->t.id().equals(f.getLeaveTypeId()));
  mvc.perform(get("/my/leave/new").with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(containsString("verifiedPeriod"))).andExpect(content().string(containsString("leave-options.js")));
  UUID id=as(applicant,()->applications.save(null,f));var docs=new ArrayList<UUID>();
  var categories=new ArrayList<>(as(applicant,()->documents.requirements(id,false)));
  if(detail==DetailKind.ABROAD||detail==DetailKind.WITHIN_PHILIPPINES)categories.add(commutation==Commutation.REQUESTED?"TRAVEL_AUTHORITY":"OTHER_REQUIRED_SUPPORT");
  for(String category:categories)docs.add(as(applicant,()->documents.upload(id,UUID.randomUUID(),applications.get(id).getVersion(),category,null,png(),"fictional.png","image/png")));
  assertThat(as(applicant,()->applications.preview(id).ready())).isTrue();resubmit(id);
  assertThat(jdbc.queryForObject("SELECT approver_id FROM leave_application_routes WHERE application_id=? AND stage='DEPARTMENT_HEAD'",UUID.class,id)).isEqualTo(head.getId());
  recommend(id,HeadDecision.FOR_APPROVAL);decide(id,AuthorityDecision.APPROVE);
  for(UUID doc:docs)as(certifier,()->{documents.review(id,doc,"ACCEPTED","Fictional review");return null;});finish(id);
  var charge=new BigDecimal(half?"0.500":"1.000");var result=jdbc.queryForMap("SELECT * FROM leave_hr_certifications WHERE application_id=?",id);
  assertThat((BigDecimal)result.get("days_with_pay")).isEqualByComparingTo(paid?charge:BigDecimal.ZERO);
  assertThat((BigDecimal)result.get("days_without_pay")).isEqualByComparingTo(paid?BigDecimal.ZERO:charge);
  assertThat((BigDecimal)result.get("balance_after")).isGreaterThanOrEqualTo(BigDecimal.ZERO);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_transactions WHERE reference=? AND source='HR_FINALIZATION'",Integer.class,id.toString())).isEqualTo(paid?1:0);
  var pdf=as(applicant,()->pdfs.generate(id,false));assertThat(pdf.content()).isNotEmpty();assertThat(as(applicant,()->pdfs.generate(id,false)).content()).isEqualTo(pdf.content());
  var evidence=fixtureJson.readTree(jdbc.queryForObject("SELECT evidence::text FROM leave_form6_documents WHERE application_id=?",String.class,id));
  assertThat(evidence.path("submission").path("detail_kind").asText()).isEqualTo(detail.name());assertThat(evidence.path("submission").path("commutation").asText()).isEqualTo(commutation.name());
  assertThat(evidence.path("hr").path("days_with_pay").decimalValue()).isEqualByComparingTo(paid?charge:BigDecimal.ZERO);
  assertThat(evidence.path("supporting").path("documents").size()).isEqualTo(docs.size());
 }
 @ParameterizedTest @ValueSource(strings={"DEPARTMENT_HEAD","MAYOR","HR_CERTIFIER"})
 void missingRouteIsHiddenAndCannotCreateSigningEvidence(String type)throws Exception{
  UUID id=as(applicant,()->applications.save(null,form(DetailKind.WITHIN_PHILIPPINES,Commutation.NOT_REQUESTED)));
  jdbc.update("UPDATE signing_authorities SET active=false WHERE department_id=? AND authority_type=?",employee.getDepartment().getId(),type);
  assertThat(as(applicant,()->applications.availableTypes())).isEmpty();
  mvc.perform(get("/my/leave").with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(not(containsString("New leave application"))));
  mvc.perform(get("/my/leave/new").with(user(principal(applicant)))).andExpect(redirectedUrl("/my/leave"));
  assertThatThrownBy(()->as(applicant,()->applicantSigning.prepare(id,applications.get(id).getVersion()))).hasMessageContaining("configuration changed");assertThat(count("leave_signing_challenges",id)).isZero();
  assertThat(as(admin,()->availability.configuration())).anyMatch(c->c.account().equals(applicant.getId())&&!c.problems().isEmpty());
 }
 @Test void mayorActionIsHiddenAndDirectPostDeniedWithoutChangingHistoricalAccess()throws Exception{
  userRoles.saveAndFlush(new UserRole(applicant,roles.findByCode(RoleCode.MAYOR).orElseThrow(),null));
  assertThat(as(applicant,()->applications.availableTypes())).isEmpty();
  mvc.perform(get("/my/leave").with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(not(containsString("New leave application"))));
  mvc.perform(post("/my/leave/new").with(user(principal(applicant))).with(csrf())).andExpect(status().isForbidden());
  assertThat(as(admin,()->availability.configuration())).anyMatch(c->c.account().equals(applicant.getId())&&c.problems().stream().anyMatch(p->p.contains("Mayor-own-leave")));
 }
 @Test void referenceOnlyTypeAndUnverifiedCreditBucketAreNotOffered()throws Exception{
  var f=new gov.lgu.hrmis.leave.type.LeaveTypeForm();f.setCode("SPECIAL");f.setName("Fictional policy pending");f.setActive(true);f.setCreditBased(true);var type=new gov.lgu.hrmis.leave.type.LeaveType(f);types.saveAndFlush(type);
  assertThat(as(applicant,()->applications.availableTypes())).extracting(LeaveApplicationService.LeaveTypeOption::code).containsExactly("VL");
  mvc.perform(get("/my/leave/new").with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(not(containsString("Fictional policy pending"))));
 }
 @Test void unconfiguredDateRangeIsRejectedBeforeSavingOrSigning()throws Exception{
  mvc.perform(post("/my/leave/new").with(user(principal(applicant))).with(csrf()).param("leaveTypeId",types.findByCode("VL").orElseThrow().getId().toString()).param("startDate",DAY.withDayOfMonth(1).toString()).param("endDate",DAY.withDayOfMonth(30).toString())).andExpect(status().isBadRequest());
  assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_applications WHERE employee_id=?",Integer.class,employee.getId())).isZero();
 }
 @Test void adminConfigurationIsNotVisibleToEmployee()throws Exception{
  mvc.perform(get("/leave-operations/intake").with(user(principal(admin)))).andExpect(status().isOk()).andExpect(content().string(containsString("Mayor-own-leave")));
  mvc.perform(get("/leave-operations/intake").with(user(principal(applicant)))).andExpect(status().isForbidden());
 }
 @Test void unresolvedSchedulePolicyIsHiddenBeforeDrafting(){
  jdbc.update("UPDATE employee_schedule_assignments SET active=false WHERE employee_id=?",employee.getId());
  var schedule=standard();schedule.setKind(gov.lgu.hrmis.work.schedule.ScheduleKind.UNCONFIRMED);assign(schedule,START,null);
  assertThat(as(applicant,()->availability.windows())).isEmpty();assertThat(as(applicant,()->applications.availableTypes())).isEmpty();
  assertThat(as(admin,()->availability.configuration())).anyMatch(c->c.account().equals(applicant.getId())&&c.problems().stream().anyMatch(p->p.contains("schedule coverage")));
 }
}
