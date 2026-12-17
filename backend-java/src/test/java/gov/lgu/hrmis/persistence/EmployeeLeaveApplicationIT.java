package gov.lgu.hrmis.persistence;
import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.account.*; import gov.lgu.hrmis.leave.type.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.identity.entity.*; import gov.lgu.hrmis.identity.authority.*;
import gov.lgu.hrmis.work.calendar.*; import gov.lgu.hrmis.work.schedule.*;
import gov.lgu.hrmis.organization.*; import gov.lgu.hrmis.security.*;
import java.util.*; import java.time.*; import java.math.*; import java.io.*;
import javax.imageio.ImageIO; import java.awt.image.BufferedImage; import java.awt.Color;
import org.junit.jupiter.api.*; import org.junit.jupiter.params.*; import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired; import org.springframework.boot.test.context.*;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc; import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles; import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile; import org.springframework.security.access.AccessDeniedException;
import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(EmployeeLeaveApplicationIT.FixedTime.class)
class EmployeeLeaveApplicationIT extends WorkIntegrationSupport {
 @TestConfiguration static class FixedTime {
  @Bean @Primary Clock fixedBusinessClock(){return Clock.fixed(Instant.parse("2026-08-31T16:30:00Z"),ZoneId.of("Asia/Manila"));}
 }
 static final LocalDate DAY=LocalDate.of(2026,7,6);
 static final String PASSWORD="Fictional test password 2026!";
 @Autowired LeaveApplicationService app; @Autowired ApplicationSigningService signing;
 @Autowired ApplicationHistoryService history; @Autowired IntakeReadinessService readiness;
 @Autowired LeaveCreditService credits; @Autowired LeaveTypeRepository leaveTypes;
 @Autowired SigningAuthorityService authorities; @Autowired OfficialCalendarService calendar;
 @Autowired MockMvc mvc;
 UserAccount applicant,head; UUID authorityId;
 List<UUID> holidays=new ArrayList<>();
 @BeforeEach void intakeFixtures(){
  employee.revise(employee.getEmployeeNo(),employee.getDepartment(),employee.getPosition(),"Example","Fictional",null,null,new BigDecimal("30000.00"),null,null,true);
  employees.saveAndFlush(employee);
  applicant=new UserAccount(employee,unique(),null,encoder.encode(PASSWORD));applicant.enable();users.saveAndFlush(applicant);
  userRoles.saveAndFlush(new UserRole(applicant,roles.findByCode(RoleCode.EMPLOYEE).orElseThrow(),null));
  head=account(RoleCode.DEPARTMENT_HEAD);
  var f=new AuthorityForm();f.setAuthorityType(AuthorityType.DEPARTMENT_HEAD);f.setUserId(head.getId());f.setDepartmentId(employee.getDepartment().getId());f.setEffectiveFrom(START);
  authorityId=as(admin,()->authorities.save(null,f));
  assign(standard(),START,null);
  for(String code:List.of("VL","SL")){
   var opening=new OpeningBalanceForm();opening.setEmployeeId(employee.getId());opening.setLeaveTypeId(type(code));opening.setAmount(new BigDecimal("15.250"));opening.setEffectiveDate(LocalDate.of(2026,6,30));
   opening.setVerified(true);opening.setSource("FICTIONAL");opening.setReference(unique());as(hr,()->credits.initialize(opening));
  }
  verify();
  completeIntakeRoute();
 }
 @AfterEach void cancelCalendar(){
  for(UUID id:holidays)jdbc.update("UPDATE official_calendar_days SET active=false WHERE id=?",id); // isolated fictional calendar fixtures only
 }
 UUID type(String code){return leaveTypes.findByCode(code).orElseThrow().getId();}
 UUID verify(){return as(hr,()->readiness.verify(employee.getId(),DAY.withDayOfMonth(1),LocalDate.of(2026,7,31),"Fictional HR verified eligibility and calendar",true));}
 ApplicationForm form(String code){
  var f=new ApplicationForm();f.setLeaveTypeId(type(code));f.setStartDate(DAY);f.setEndDate(DAY);f.setCommutation(Commutation.NOT_REQUESTED);
  if(code.equals("VL")){f.setDetailKind(DetailKind.WITHIN_PHILIPPINES);f.setLocation("Fictional local destination");}
  else{f.setDetailKind(DetailKind.OUT_PATIENT);f.setIllness("Fictional illness");}return f;
 }
 UUID draft(){return as(applicant,()->app.save(null,form("VL")));}
 UUID token(UUID id){return as(applicant,()->signing.prepare(id,app.get(id).getVersion()));}
 UUID submit(UUID id,UUID token){return as(applicant,()->signing.submit(id,token,PASSWORD,png(),"image/png"));}
 byte[] png(){
  try{var image=new BufferedImage(600,200,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,600,200);g.setColor(Color.BLACK);g.drawLine(40,40,250,120);g.drawLine(250,120,430,55);g.dispose();var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();}
  catch(IOException e){throw new IllegalStateException(e);}
 }
 long count(String table,UUID id){return jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE application_id=?",Long.class,id);}
 List<String> ledger(){return jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_transactions t ORDER BY id",String.class);}
 void remainsDraft(UUID id){assertThat(as(applicant,()->app.get(id).getStatus())).isEqualTo(ApplicationStatus.DRAFT);for(String table:List.of("leave_applicant_signatures","leave_application_routes","leave_application_events"))assertThat(count(table,id)).isZero();}

 @Test void validSubmissionSnapshotsRoutesSignsAndDoesNotPost(){
  var before=ledger();UUID id=draft(),challenge=token(id);assertThat(submit(id,challenge)).isEqualTo(id);
  var a=as(applicant,()->app.get(id));assertThat(a.getStatus()).isEqualTo(ApplicationStatus.PENDING_DEPARTMENT_HEAD);
  assertThat(a.getWorkingDays()).isEqualByComparingTo("1.000");assertThat(a.getEstimatedCharge()).isEqualByComparingTo("1.000");
  assertThat(a.getFilingDate()).isEqualTo(LocalDate.of(2026,9,1));assertThat(a.getSubmittedAt()).isEqualTo(Instant.parse("2026-08-31T16:30:00Z"));
  assertThat(a.getSalarySnapshot()).isEqualByComparingTo("30000.00");assertThat(a.getFirstNameSnapshot()).isEqualTo("Fictional");
  assertThat(count("leave_applicant_signatures",id)).isEqualTo(1);assertThat(count("leave_application_routes",id)).isEqualTo(1);assertThat(count("leave_application_events",id)).isEqualTo(2);
  assertThat(jdbc.queryForObject("SELECT approver_id FROM leave_application_routes WHERE application_id=?",UUID.class,id)).isEqualTo(head.getId());
  var data=as(applicant,()->history.signature(id));assertThat(jdbc.queryForObject("SELECT sha256 FROM leave_applicant_signatures WHERE application_id=?",String.class,id)).isEqualTo(SignatureImage.hash(data));
  assertThat(ledger()).isEqualTo(before);
 }
 @Test void incompleteDraftEditableAndDeletableButCriticalRangeRejected(){
  var id=as(applicant,()->app.save(null,new ApplicationForm()));assertThat(as(applicant,()->app.preview(id).ready())).isFalse();
  var f=form("VL");f.setVersion(0L);as(applicant,()->app.save(id,f));assertThat(as(applicant,()->app.get(id).getVersion())).isEqualTo(1);
  as(applicant,()->{assertThatThrownBy(()->app.save(id,f)).isInstanceOf(MasterDataConflictException.class);return null;});
  f.setVersion(1L);f.setEndDate(DAY.minusDays(1));as(applicant,()->{assertThatThrownBy(()->app.save(id,f)).isInstanceOf(FoundationValidationException.class);return null;});
  as(applicant,()->{app.delete(id,1);return null;});assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_applications WHERE id=?",Long.class,id)).isZero();
 }
 @Test void anotherEmployeeCannotReadEditDeletePreviewOrFetchSignature() throws Exception{
  UUID id=draft();var other=account(RoleCode.EMPLOYEE);
  var department=departments.saveAndFlush(new gov.lgu.hrmis.organization.department.Department(unique(),"Fictional other"));
  var e=employees.saveAndFlush(new gov.lgu.hrmis.employee.entity.Employee(unique(),department,employee.getPosition(),"Other","Fictional",null,null,null,null,null));
  jdbc.update("UPDATE user_accounts SET employee_id=? WHERE id=?",e.getId(),other.getId());
  for(String suffix:List.of("","/edit","/signature"))mvc.perform(get("/my/leave/"+id+suffix).with(user(principal(other)))).andExpect(status().isNotFound());
  as(other,()->{
   assertThatThrownBy(()->app.get(id)).isInstanceOf(MasterDataNotFoundException.class);
   assertThatThrownBy(()->app.preview(id)).isInstanceOf(MasterDataNotFoundException.class);
   assertThatThrownBy(()->app.save(id,form("VL"))).isInstanceOf(MasterDataNotFoundException.class);
   assertThatThrownBy(()->app.delete(id,0)).isInstanceOf(MasterDataNotFoundException.class);return null;
  });remainsDraft(id);
 }
 @ParameterizedTest @EnumSource(value=RoleCode.class,names="EMPLOYEE",mode=EnumSource.Mode.EXCLUDE)
 void otherRolesCannotImpersonateEmployee(RoleCode role)throws Exception{
  var actor=account(role);mvc.perform(get("/my/leave").with(user(principal(actor)))).andExpect(status().isForbidden());
  mvc.perform(post("/my/leave/new").with(user(principal(actor))).with(csrf())).andExpect(status().isForbidden());
  as(actor,()->{assertThatThrownBy(()->app.save(null,form("VL"))).isInstanceOf(AccessDeniedException.class);return null;});
 }
 @Test void formsRenderCsrfAndMassAssignmentRemainProtected()throws Exception{
  mvc.perform(get("/my/leave").with(user(principal(applicant)))).andExpect(status().isOk());
  mvc.perform(get("/my/leave/new").with(user(principal(applicant)))).andExpect(status().isOk());
  mvc.perform(post("/my/leave/new").with(user(principal(applicant)))).andExpect(status().isForbidden());
  mvc.perform(post("/my/leave/new").with(user(principal(applicant))).with(csrf()).param("employeeId",UUID.randomUUID().toString())
   .param("status","PENDING_DEPARTMENT_HEAD").param("estimatedCharge","0").param("approverId",applicant.getId().toString()))
   .andExpect(status().is3xxRedirection());
  var a=as(applicant,()->app.list().getFirst());assertThat(a.getEmployeeId()).isEqualTo(employee.getId());assertThat(a.getStatus()).isEqualTo(ApplicationStatus.DRAFT);
  assertThat(a.getEstimatedCharge()).isNull();
  mvc.perform(get("/my/leave/"+a.getId()).with(user(principal(applicant)))).andExpect(status().isOk());
  mvc.perform(get("/my/leave/"+a.getId()+"/edit").with(user(principal(applicant)))).andExpect(status().isOk());
 }
 @Test void signatureScreenAndMultipartSubmissionRender()throws Exception{
  UUID id=draft();
  mvc.perform(post("/my/leave/"+id+"/sign").with(user(principal(applicant))).with(csrf()).param("version","0")).andExpect(status().isOk()).andExpect(content().string(containsString("signature-canvas")));
  UUID challenge=token(id);
  mvc.perform(multipart("/my/leave/"+id+"/submit").file(new MockMultipartFile("signature","../../run.exe","image/png",png()))
   .param("challenge",challenge.toString()).param("currentPassword",PASSWORD).with(user(principal(applicant))).with(csrf())).andExpect(status().is3xxRedirection());
  mvc.perform(get("/my/leave/"+id).with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(containsString("Pending Department Head")));
  mvc.perform(get("/my/leave/"+id+"/signature").with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
 }
 @Test void repeatedPreviewPreservesAuditAndLedgerAndHalfDay(){
  var f=form("VL");f.setEndDate(DAY.plusDays(6));f.setPartialDate(DAY);f.setPartialFraction(new BigDecimal("0.500"));UUID id=as(applicant,()->app.save(null,f));
  var before=ledger();long audits=jdbc.queryForObject("SELECT count(*) FROM audit_logs",Long.class);
  var p=as(applicant,()->app.preview(id));assertThat(p.workingDays()).isEqualByComparingTo("4.500");assertThat(p.deduction().calculation().chargeableUnits()).isEqualByComparingTo("4.500");
  assertThat(as(applicant,()->app.preview(id))).isEqualTo(p);assertThat(ledger()).isEqualTo(before);assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs",Long.class)).isEqualTo(audits);
 }
 @Test void invalidPasswordRollsBackAndRecordsRealAuthenticationFailure(){
  UUID id=draft(),t=token(id);as(applicant,()->{assertThatThrownBy(()->signing.submit(id,t,"wrong",png(),"image/png")).isInstanceOf(FoundationValidationException.class);return null;});remainsDraft(id);
  assertThat(jdbc.queryForObject("SELECT failed_login_attempts FROM user_accounts WHERE id=?",Integer.class,applicant.getId())).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='SUBMITTED'",Long.class,id)).isZero();
 }
 @Test void absentSignatureAndWrongChallengeCannotSubmit(){
  UUID id=draft(),t=token(id);
  as(applicant,()->{assertThatThrownBy(()->signing.submit(id,t,PASSWORD,null,"image/png")).isInstanceOf(FoundationValidationException.class);return null;});
  as(applicant,()->{assertThatThrownBy(()->signing.submit(id,UUID.randomUUID(),PASSWORD,png(),"image/png")).isInstanceOf(FoundationValidationException.class);return null;});remainsDraft(id);
 }
 @Test void disabledAccountCannotSubmit(){
  UUID id=draft(),t=token(id);jdbc.update("UPDATE user_accounts SET enabled=false WHERE id=?",applicant.getId());
  as(applicant,()->{assertThatThrownBy(()->signing.submit(id,t,PASSWORD,png(),"image/png")).isInstanceOf(AccessDeniedException.class);return null;});
  assertThat(count("leave_applicant_signatures",id)).isZero();
 }
 @Test void missingDepartmentHeadRollsBackAllArtifacts(){
  UUID id=draft(),t=token(id);jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",authorityId);
  assertThatThrownBy(()->submit(id,t)).isInstanceOf(FoundationValidationException.class);remainsDraft(id);
 }
 @Test void auditFailureRollsBackSubmissionSignatureAndRoute(){
  UUID id=draft(),t=token(id);
  jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT application_audit_failure CHECK(action<>'SUBMITTED') NOT VALID");
  try{assertThatThrownBy(()->submit(id,t)).isInstanceOf(DataIntegrityViolationException.class);}
  finally{jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT application_audit_failure");}
  remainsDraft(id);
 }
 @Test void retryHasOneSignatureRouteAndHistory(){
  UUID id=draft(),t=token(id);var reference=as(applicant,()->app.get(id).getReference());submit(id,t);jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",authorityId);submit(id,t);
  assertThat(count("leave_applicant_signatures",id)).isEqualTo(1);assertThat(count("leave_application_routes",id)).isEqualTo(1);assertThat(count("leave_application_events",id)).isEqualTo(2);
  assertThat(as(applicant,()->app.get(id).getReference())).isEqualTo(reference);
 }
 @Test void concurrentSubmissionCannotDuplicateArtifacts()throws Exception{
  UUID id=draft(),t=token(id);
  var results=parallel(()->{try{return submit(id,t);}catch(org.springframework.dao.ConcurrencyFailureException e){return null;}},
   ()->{try{return submit(id,t);}catch(org.springframework.dao.ConcurrencyFailureException e){return null;}});
  assertThat(results).contains(id);assertThat(count("leave_applicant_signatures",id)).isEqualTo(1);assertThat(count("leave_application_events",id)).isEqualTo(2);
 }
 @Test void submittedFactsAndRouteSurviveEmployeeAndAuthorityChanges(){
  UUID id=draft();submit(id,token(id));var before=as(applicant,()->app.get(id));var preview=as(applicant,()->app.preview(id));
  var d=departments.saveAndFlush(new gov.lgu.hrmis.organization.department.Department(unique(),"Fictional transfer"));
  var p=positions.saveAndFlush(new gov.lgu.hrmis.organization.position.Position("Fictional new position"));
  jdbc.update("UPDATE employees SET first_name='Changed',department_id=?,position_id=?,salary=999 WHERE id=?",d.getId(),p.getId(),employee.getId());
  jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",authorityId);
  var after=as(applicant,()->app.get(id));assertThat(after.getFirstNameSnapshot()).isEqualTo(before.getFirstNameSnapshot());assertThat(after.getDepartmentSnapshot()).isEqualTo(before.getDepartmentSnapshot());
  assertThat(after.getPositionSnapshot()).isEqualTo(before.getPositionSnapshot());assertThat(after.getSalarySnapshot()).isEqualTo(before.getSalarySnapshot());
  assertThat(as(applicant,()->app.preview(id))).isEqualTo(preview);assertThat(jdbc.queryForObject("SELECT approver_id FROM leave_application_routes WHERE application_id=?",UUID.class,id)).isEqualTo(head.getId());
 }
 @Test void submittedApplicationAndArtifactsCannotBeEditedOrDeletedEvenBySql(){
  UUID id=draft();submit(id,token(id));
  as(applicant,()->{assertThatThrownBy(()->app.save(id,form("VL"))).isInstanceOf(MasterDataConflictException.class);assertThatThrownBy(()->app.delete(id,1)).isInstanceOf(MasterDataConflictException.class);return null;});
  for(String table:List.of("leave_applications","leave_applicant_signatures","leave_application_routes","leave_application_events"))
   assertThatThrownBy(()->jdbc.update("DELETE FROM "+table+" WHERE "+(table.equals("leave_applications")?"id":"application_id")+"=?",id)).isInstanceOf(DataIntegrityViolationException.class);
  assertThatThrownBy(()->jdbc.update("UPDATE leave_applicant_signatures SET sha256=? WHERE application_id=?","0".repeat(64),id)).isInstanceOf(DataIntegrityViolationException.class);
  assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET location='tamper' WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
 }
 @Test void missingReadinessOrScheduleBlocksSubmission(){
  UUID id=draft();jdbc.update("UPDATE leave_intake_clearances SET active=false WHERE employee_id=?",employee.getId());
  assertThat(as(applicant,()->app.preview(id).ready())).isFalse();assertThatThrownBy(()->token(id)).isInstanceOf(FoundationValidationException.class);
  verify();jdbc.update("UPDATE employee_schedule_assignments SET active=false WHERE employee_id=?",employee.getId());
  assertThat(as(applicant,()->app.preview(id).deduction().calculation().chargeableUnits())).isNull();remainsDraft(id);
 }
 @Test void form6ConditionalFieldsBlockUnsafeCasesAndSupportedSickLeaveSubmits(){
  var f=form("VL");f.setLocation(null);UUID id=as(applicant,()->app.save(null,f));
  assertThat(as(applicant,()->app.preview(id).blockers())).anyMatch(s->s.contains("location"));
  var sick=form("SL");UUID sl=as(applicant,()->app.save(null,sick));submit(sl,token(sl));
  sick.setIllness(null);UUID missing=as(applicant,()->app.save(null,sick));assertThat(as(applicant,()->app.preview(missing).blockers())).anyMatch(s->s.contains("illness"));
  sick.setIllness("Fictional");sick.setEndDate(DAY.plusDays(6));UUID longer=as(applicant,()->app.save(null,sick));
  assertThat(as(applicant,()->app.preview(longer).ready())).isTrue();submit(longer,token(longer));
 }
 @Test void savedEditInvalidatesSigningChallenge(){
  UUID id=draft(),t=token(id);var f=form("VL");f.setVersion(0L);f.setLocation("Updated fictional destination");as(applicant,()->app.save(id,f));
  assertThatThrownBy(()->submit(id,t)).isInstanceOf(MasterDataConflictException.class);remainsDraft(id);
 }
 @Test void directSqlCannotSkipDraftOrSubmissionArtifacts(){
  assertThatThrownBy(()->jdbc.update("INSERT INTO leave_applications(reference,employee_id,created_by,status) VALUES(?,?,?,'PENDING_DEPARTMENT_HEAD')",unique(),employee.getId(),applicant.getId())).isInstanceOf(DataIntegrityViolationException.class);
  UUID id=draft();
  assertThatThrownBy(()->jdbc.update("INSERT INTO leave_application_events(application_id,actor_id,occurred_at,action,stage) VALUES(?,?,now(),'SUBMITTED','DEPARTMENT_HEAD')",id,applicant.getId())).isInstanceOf(DataIntegrityViolationException.class);
  remainsDraft(id);
 }
 @Test void hrReadinessScreenAndEmployeeDenial()throws Exception{
  mvc.perform(get("/leave-intake-readiness").with(user(principal(hr)))).andExpect(status().isOk());
  mvc.perform(post("/leave-intake-readiness").with(user(principal(applicant))).with(csrf())).andExpect(status().isForbidden());
  as(applicant,()->{assertThatThrownBy(()->readiness.verify(employee.getId(),DAY,DAY,"fake",true)).isInstanceOf(AccessDeniedException.class);return null;});
 }
 @Test void holidayExclusionUsesVerifiedCalendarAndCalendarChangesInvalidateReadiness(){
  UUID id=draft();var f=new CalendarDayForm();f.setDate(DAY);f.setName("Fictional application holiday");f.setType(CalendarDayType.REGULAR_HOLIDAY);f.setSourceReference("Fictional declaration");
  UUID holiday=as(hr,()->calendar.save(null,f));holidays.add(holiday);
  assertThat(as(applicant,()->app.preview(id).ready())).isFalse();
  verify();var p=as(applicant,()->app.preview(id));assertThat(p.workingDays()).isEqualByComparingTo("0.000");
  assertThat(p.deduction().calculation().chargeableUnits()).isEqualByComparingTo("0.000");assertThat(p.ready()).isFalse();
 }
 @Test void compressedScheduleDistinguishesDaysAndCreditsAndHandlesTransition(){
  UUID assignment=jdbc.queryForObject("SELECT id FROM employee_schedule_assignments WHERE employee_id=?",UUID.class,employee.getId());
  var old=as(admin,()->assignments.get(assignment));var change=assignment(old.scheduleId(),START,DAY.minusDays(1));change.setVersion(0L);
  as(admin,()->assignments.save(assignment,change));assign(compressed(),DAY,null);
  UUID id=draft();var p=as(applicant,()->app.preview(id));assertThat(p.workingDays()).isEqualByComparingTo("1.000");
  assertThat(p.deduction().calculation().chargeableUnits()).isEqualByComparingTo("1.250");
  var f=form("VL");f.setStartDate(DAY.minusDays(3));UUID across=as(applicant,()->app.save(null,f));
  var acrossPreview=as(applicant,()->app.preview(across));assertThat(acrossPreview.workingDays()).isEqualByComparingTo("2.000");
  assertThat(acrossPreview.deduction().calculation().chargeableUnits()).isEqualByComparingTo("2.250");
 }
 @ParameterizedTest @CsvSource({"14.250,0.000,true","15.250,-1.000,true"})
 void zeroAndNegativeProjectedBalancesArePreservedWithoutPosting(String debit,String expected,boolean ready){
  var accountId=jdbc.queryForObject("SELECT id FROM leave_accounts WHERE employee_id=? AND leave_type_id=?",UUID.class,employee.getId(),type("VL"));
  var adjustment=new gov.lgu.hrmis.leave.transaction.AdjustmentForm();adjustment.setType(gov.lgu.hrmis.leave.transaction.TransactionType.ADJUSTMENT_DEBIT);
  adjustment.setAmount(new BigDecimal(debit));adjustment.setEffectiveDate(DAY);adjustment.setReference(unique());adjustment.setRemarks("Fictional balance setup");
  as(hr,()->credits.adjust(accountId,adjustment));UUID id=draft();var before=ledger();var p=as(applicant,()->app.preview(id));
  assertThat(p.deduction().projectedBalance()).isEqualByComparingTo(expected);assertThat(p.ready()).isEqualTo(ready);assertThat(ledger()).isEqualTo(before);
  if(new BigDecimal(expected).signum()<0)assertThat(p.warnings()).anyMatch(w->w.contains("without pay"));
 }
 @Test void onlyOwnerCanReadSharedCalculationAndOriginalHrApisStayRestricted(){
  as(applicant,()->{
   assertThatThrownBy(()->credits.list()).isInstanceOf(AccessDeniedException.class);
   assertThatThrownBy(()->authorities.resolve(AuthorityType.DEPARTMENT_HEAD,employee.getDepartment().getId(),DAY)).isInstanceOf(AccessDeniedException.class);
   assertThat(app.balances()).hasSize(2);return null;
  });
 }
 @Test void expiredChallengeAndChangedBalanceRequireFreshReview(){
  UUID id=draft(),challenge=token(id);
  // Advance expiry in test fixture by replacing the application's challenge with a separately inserted expired one.
  UUID expired=UUID.randomUUID();
  jdbc.update("INSERT INTO leave_signing_challenges(id,application_id,actor_id,application_version,credentials_version,intent_hash,created_at,expires_at) SELECT ?,application_id,actor_id,application_version,credentials_version,intent_hash,created_at-interval '1 day',expires_at-interval '1 day' FROM leave_signing_challenges WHERE id=?",expired,challenge);
  assertThatThrownBy(()->submit(id,expired)).isInstanceOf(MasterDataConflictException.class);remainsDraft(id);
  var accountId=jdbc.queryForObject("SELECT id FROM leave_accounts WHERE employee_id=? AND leave_type_id=?",UUID.class,employee.getId(),type("VL"));
  var f=new gov.lgu.hrmis.leave.transaction.AdjustmentForm();f.setType(gov.lgu.hrmis.leave.transaction.TransactionType.ADJUSTMENT_CREDIT);f.setAmount(BigDecimal.ONE);f.setEffectiveDate(DAY);f.setReference(unique());f.setRemarks("Fictional updated balance");as(hr,()->credits.adjust(accountId,f));
  assertThatThrownBy(()->submit(id,challenge)).isInstanceOf(MasterDataConflictException.class);remainsDraft(id);
 }
 @Test void invalidPartialCombinationAndInactiveLeaveTypeAreRejected(){
  var f=form("VL");f.setPartialDate(DAY);f.setPartialFraction(new BigDecimal("0.333"));
  as(applicant,()->{assertThatThrownBy(()->app.save(null,f)).isInstanceOf(FoundationValidationException.class);return null;});
  f.setPartialFraction(new BigDecimal("0.500"));f.setPartialDate(DAY.plusDays(1));
  as(applicant,()->{assertThatThrownBy(()->app.save(null,f)).isInstanceOf(FoundationValidationException.class);return null;});
 }
 @Test void sickLeaveUsesConfiguredDocumentsWhileThirtyDayClearanceRemainsBlocked(){
  var f=form("SL");f.setStartDate(LocalDate.of(2026,9,2));f.setEndDate(f.getStartDate());
  UUID future=as(applicant,()->app.save(null,f));assertThat(as(applicant,()->app.preview(future).blockers())).noneMatch(b->b.contains("intake is not available"));
  var longLeave=form("VL");longLeave.setStartDate(LocalDate.of(2026,7,1));longLeave.setEndDate(LocalDate.of(2026,7,30));
  UUID id=as(applicant,()->app.save(null,longLeave));assertThat(as(applicant,()->app.preview(id).blockers())).anyMatch(b->b.contains("1–29"));
 }
 @ParameterizedTest @EnumSource(DetailKind.class)
 void form6SupportedDetailsAndCommutationAreCaptured(DetailKind kind){
  boolean vacation=kind==DetailKind.WITHIN_PHILIPPINES||kind==DetailKind.ABROAD;
  var f=form(vacation?"VL":"SL");f.setDetailKind(kind);f.setCommutation(Commutation.REQUESTED);
  UUID id=as(applicant,()->app.save(null,f));assertThat(as(applicant,()->app.preview(id).ready())).isTrue();
  submit(id,token(id));
  var a=as(applicant,()->app.get(id));assertThat(a.getStatus()).isEqualTo(ApplicationStatus.PENDING_DEPARTMENT_HEAD);assertThat(a.getDetailKind()).isEqualTo(kind);assertThat(a.getCommutation()).isEqualTo(Commutation.REQUESTED);
 }
 @Test void inactiveTypePreventsDraftCreation(){
  UUID sl=type("SL");jdbc.update("UPDATE leave_types SET active=false WHERE id=?",sl);
  try{as(applicant,()->{assertThatThrownBy(()->app.save(null,form("SL"))).isInstanceOf(FoundationValidationException.class);return null;});}
  finally{jdbc.update("UPDATE leave_types SET active=true WHERE id=?",sl);}
 }
 @Test void submissionMultipartWithoutCsrfIsRejected()throws Exception{
  UUID id=draft(),challenge=token(id);
  mvc.perform(multipart("/my/leave/"+id+"/submit").file(new MockMultipartFile("signature","signature.png","image/png",png()))
   .param("challenge",challenge.toString()).param("currentPassword",PASSWORD).with(user(principal(applicant)))).andExpect(status().isForbidden());remainsDraft(id);
 }
}
