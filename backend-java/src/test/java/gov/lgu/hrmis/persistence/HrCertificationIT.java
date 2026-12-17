package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.account.*;
import gov.lgu.hrmis.leave.type.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.authority.*;
import gov.lgu.hrmis.organization.*;
import java.util.*;
import java.time.*;
import java.math.BigDecimal;
import java.io.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.dao.*;
import org.springframework.security.access.AccessDeniedException;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(HrCertificationIT.FixedTime.class)
class HrCertificationIT extends WorkIntegrationSupport {
    @TestConfiguration static class FixedTime {
        @Bean @Primary Clock fixedBusinessClock() { return Clock.fixed(Instant.parse("2026-08-31T16:30:00Z"),ZoneId.of("Asia/Manila")); }
    }
    static final LocalDate DAY=LocalDate.of(2026,7,6);
    static final String PASSWORD="Fictional test password 2026!";
    @Autowired LeaveApplicationService app;
    @Autowired ApplicationSigningService applicantSigning;
    @Autowired ApplicationHistoryService history;
    @Autowired IntakeReadinessService readiness;
    @Autowired LeaveCreditService credits;
    @Autowired LeaveTypeRepository leaveTypes;
    @Autowired SigningAuthorityService authorities;
    @Autowired DepartmentHeadService heads;
    @Autowired DepartmentHeadSigningService signing;
    @Autowired MockMvc mvc;
    UserAccount applicant,head;
    UUID headAssignment;
    List<UUID> executiveAssignments=new ArrayList<>();

    @BeforeEach void intake() {
        employee.revise(employee.getEmployeeNo(),employee.getDepartment(),employee.getPosition(),"Example","Fictional",null,null,new BigDecimal("30000.00"),null,null,true);
        employees.saveAndFlush(employee);
        applicant=new UserAccount(employee,unique(),null,encoder.encode(PASSWORD));applicant.enable();users.saveAndFlush(applicant);
        userRoles.saveAndFlush(new UserRole(applicant,roles.findByCode(RoleCode.EMPLOYEE).orElseThrow(),null));
        head=account(RoleCode.DEPARTMENT_HEAD);
        headAssignment=authority(AuthorityType.DEPARTMENT_HEAD,head,employee.getDepartment().getId(),START,null);
        assign(standard(),START,null);
        var opening=new OpeningBalanceForm();opening.setEmployeeId(employee.getId());opening.setLeaveTypeId(type());
        opening.setAmount(new BigDecimal("15.250"));opening.setEffectiveDate(LocalDate.of(2026,6,30));
        opening.setVerified(true);opening.setSource("FICTIONAL");opening.setReference(unique());as(hr,()->credits.initialize(opening));
        as(hr,()->readiness.verify(employee.getId(),DAY.withDayOfMonth(1),LocalDate.of(2026,7,31),"Fictional verified coverage",true));
    }
    @AfterEach void retireExecutives() { for(UUID id:executiveAssignments)jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",id); }
    UUID type() { return leaveTypes.findByCode("VL").orElseThrow().getId(); }
    UUID authority(AuthorityType type,UserAccount user,UUID department,LocalDate from,LocalDate through) {
        var f=new AuthorityForm();f.setAuthorityType(type);f.setUserId(user.getId());f.setDepartmentId(department);f.setEffectiveFrom(from);f.setEffectiveTo(through);
        UUID id=as(admin,()->authorities.save(null,f));if(type!=AuthorityType.DEPARTMENT_HEAD)executiveAssignments.add(id);return id;
    }
    UUID executive(AuthorityType type) { return authority(type,account(RoleCode.valueOf(type.name())),employee.getDepartment().getId(),START,null); }
    ApplicationForm form() {
        var f=new ApplicationForm();f.setLeaveTypeId(type());f.setStartDate(DAY);f.setEndDate(DAY);
        f.setCommutation(Commutation.NOT_REQUESTED);f.setDetailKind(DetailKind.WITHIN_PHILIPPINES);f.setLocation("Fictional destination");return f;
    }
    UUID draft() { return as(applicant,()->app.save(null,form())); }
    UUID submitted() {
        UUID id=draft();resubmit(id);return id;
    }
    void resubmit(UUID id) { withCompleteIntakeRoute(()->as(applicant,()->applicantSigning.submit(id,applicantSigning.prepare(id,app.get(id).getVersion()),PASSWORD,png(),"image/png"))); }
    HeadActionForm action(UUID id,HeadDecision decision,String remarks) {
        var f=new HeadActionForm();f.setVersion(as(applicant,()->app.get(id).getVersion()));f.setDecision(decision);f.setRemarks(remarks);return f;
    }
    UUID token(UUID id,HeadDecision decision) { return as(head,()->signing.prepare(id,action(id,decision,"Fictional recommendation reason"))); }
    UUID commit(UUID id,UUID token) { return as(head,()->signing.commit(id,token,PASSWORD,png(),"image/png")); }
    byte[] png() {
        try { var image=new BufferedImage(600,200,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
            g.setColor(Color.WHITE);g.fillRect(0,0,600,200);g.setColor(Color.BLACK);g.drawLine(40,40,250,120);g.drawLine(250,120,430,55);g.dispose();
            var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();
        } catch(IOException e) { throw new IllegalStateException(e); }
    }
    long count(String table,UUID id) { return jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE application_id=?",Long.class,id); }
    List<String> ledger() { return jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_transactions t ORDER BY id",String.class); }
    ApplicationStatus statusOf(UUID id) { return as(applicant,()->app.get(id).getStatus()); }

    @Autowired ApprovingAuthorityService executives;
    @Autowired ApprovingAuthoritySigningService decisions;
    UserAccount executiveUser;
    UUID executiveAssignment;
    UUID routed(AuthorityType type,HeadDecision recommendation) {
        executiveAssignment=executive(type);
        executiveUser=users.findById(jdbc.queryForObject("SELECT user_id FROM signing_authorities WHERE id=?",UUID.class,executiveAssignment)).orElseThrow();
        UUID id=submitted();commit(id,token(id,recommendation));return id;
    }
    UUID routed() { return routed(AuthorityType.MAYOR,HeadDecision.FOR_APPROVAL); }
    UUID certifier(UUID department) { return authority(AuthorityType.HR_CERTIFIER,account(RoleCode.HR),department,START,null); }
    AuthorityDecisionForm decision(UUID id,AuthorityDecision value) {
        var f=new AuthorityDecisionForm();f.setVersion(as(applicant,()->app.get(id).getVersion()));f.setDecision(value);f.setRemarks("Fictional decision reason");

        return f;
    }
    UUID decisionToken(UUID id,AuthorityDecision value) { return as(executiveUser,()->decisions.prepare(id,decision(id,value))); }

    @Autowired HrCertificationService certification;
    @Autowired HrCertificationSigningService hrSigning;
    @Autowired gov.lgu.hrmis.work.calendar.OfficialCalendarService calendar;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    LeaveAccountRepository accountRepository;
    UserAccount hrUser;UUID hrAssignment;
    List<UUID> holidayIds=new ArrayList<>();
    @AfterEach void retireHolidays(){for(UUID id:holidayIds)jdbc.update("UPDATE official_calendar_days SET active=false WHERE id=?",id);}
    UUID approved() {
        UUID id=routed();hrUser=account(RoleCode.HR);
        hrAssignment=authority(AuthorityType.HR_CERTIFIER,hrUser,employee.getDepartment().getId(),START,null);
        as(executiveUser,()->decisions.commit(id,decisionToken(id,AuthorityDecision.APPROVE),PASSWORD,png(),"image/png"));return id;
    }
    UUID anotherApproved() {
        UUID id=submitted();commit(id,token(id,HeadDecision.FOR_APPROVAL));
        as(executiveUser,()->decisions.commit(id,decisionToken(id,AuthorityDecision.APPROVE),PASSWORD,png(),"image/png"));return id;
    }
    UUID hrToken(UUID id){return as(hrUser,()->hrSigning.prepare(id,certification.get(id).getVersion()));}
    UUID finish(UUID id,UUID token){return as(hrUser,()->hrSigning.commit(id,token,PASSWORD,png(),"image/png"));}
    UUID accountId(){return accountRepository.findByEmployeeIdAndLeaveTypeId(employee.getId(),type()).orElseThrow().getId();}
    long deductions(UUID id){return jdbc.queryForObject("SELECT count(*) FROM leave_transactions WHERE source='HR_FINALIZATION' AND reference=?",Long.class,id.toString());}
    void pendingHr(UUID id){
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_HR_CERTIFICATION);
        assertThat(deductions(id)).isZero();assertThat(count("leave_hr_certifications",id)).isZero();
        assertThat(count("leave_application_events",id)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='HR_CERTIFIED_FINALIZED'",Long.class,id)).isZero();
    }
    void adjust(String value,boolean debit) {
        var f=new gov.lgu.hrmis.leave.transaction.AdjustmentForm();f.setType(debit?gov.lgu.hrmis.leave.transaction.TransactionType.ADJUSTMENT_DEBIT:gov.lgu.hrmis.leave.transaction.TransactionType.ADJUSTMENT_CREDIT);
        f.setAmount(new BigDecimal(value));f.setEffectiveDate(LocalDate.of(2026,9,1));f.setReference(unique());f.setRemarks("Fictional adjustment");
        as(hr,()->credits.adjust(accountId(),f));
    }
    void newSchedule(gov.lgu.hrmis.work.schedule.ScheduleForm f) {
        jdbc.update("UPDATE employee_schedule_assignments SET active=false WHERE employee_id=?",employee.getId());assign(f,START,null);
    }
    void holiday(LocalDate date) {
        var f=new gov.lgu.hrmis.work.calendar.CalendarDayForm();f.setDate(date);f.setName("Fictional holiday");f.setType(gov.lgu.hrmis.work.calendar.CalendarDayType.REGULAR_HOLIDAY);
        f.setSourceReference(unique());f.setAnnouncedOn(DAY.minusDays(14));holidayIds.add(as(admin,()->calendar.save(null,f)));
    }
    void renew(){as(hr,()->readiness.verify(employee.getId(),DAY.withDayOfMonth(1),LocalDate.of(2026,7,31),unique(),true));}

    @Test void routedHrFinalizesExactlyOnceAndEmployeeSeesBalanceAndHistory()throws Exception {
        UUID id=approved();var before=ledger();String submitted=as(applicant,()->app.get(id).getCalculationSnapshot());
        assertThat(as(hrUser,()->certification.inbox())).extracting(r->r.get("id")).contains(id);
        mvc.perform(get("/hr-certification/leave").with(user(principal(hrUser)))).andExpect(status().isOk());
        mvc.perform(get("/hr-certification/leave/"+id).with(user(principal(hrUser)))).andExpect(status().isOk()).andExpect(content().string(containsString("Current final validation")));
        UUID token=hrToken(id);finish(id,token);
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.FINALIZED);assertThat(deductions(id)).isEqualTo(1);
        var row=jdbc.queryForMap("SELECT h.*,t.amount,t.reference,t.source FROM leave_hr_certifications h JOIN leave_transactions t ON t.id=h.transaction_id WHERE h.application_id=?",id);
        assertThat((BigDecimal)row.get("certified_charge")).isEqualByComparingTo("1.000");assertThat(row.get("amount")).isEqualTo(row.get("certified_charge"));
        assertThat((BigDecimal)row.get("balance_after")).isEqualByComparingTo("14.250");assertThat(row.get("reference")).isEqualTo(id.toString());assertThat(row.get("source")).isEqualTo("HR_FINALIZATION");
        assertThat(ledger()).containsAll(before).hasSize(before.size()+1);assertThat(as(applicant,()->app.get(id).getCalculationSnapshot())).isEqualTo(submitted);
        assertThat(as(hrUser,()->certification.inbox())).extracting(r->r.get("id")).doesNotContain(id);
        for(int i=0;i<2;i++)assertThatThrownBy(()->finish(id,token)).isInstanceOf(MasterDataConflictException.class);
        assertThatThrownBy(()->hrToken(id)).isInstanceOf(MasterDataConflictException.class);
        mvc.perform(get("/my/leave/"+id).with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(containsString("Finalized"))).andExpect(content().string(containsString("14.250")));
        mvc.perform(get("/hr-certification/leave/"+id).with(user(principal(hrUser)))).andExpect(status().isOk());
        mvc.perform(get("/hr-certification/leave/"+id+"/signature").with(user(principal(hrUser)))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        assertThat(as(applicant,()->history.events(id))).extracting(r->r.get("action")).endsWith("HR_CERTIFIED_FINALIZED");
        assertThat(deductions(id)).isEqualTo(1);
    }
    @ParameterizedTest @EnumSource(value=RoleCode.class,names={"HR","SYSTEM_ADMIN","DEPARTMENT_HEAD","MAYOR","VICE_MAYOR","EMPLOYEE"})
    void unrelatedAccountDeniedReadPrepareCommitAndSignature(RoleCode role)throws Exception {
        UUID id=approved(),token=hrToken(id);var stranger=account(role);var before=ledger();
        as(stranger,()->{assertThatThrownBy(()->certification.get(id)).isInstanceOfAny(AccessDeniedException.class,MasterDataNotFoundException.class);
            assertThatThrownBy(()->hrSigning.prepare(id,0)).isInstanceOfAny(AccessDeniedException.class,MasterDataNotFoundException.class);
            assertThatThrownBy(()->hrSigning.commit(id,token,PASSWORD,png(),"image/png")).isInstanceOfAny(AccessDeniedException.class,MasterDataNotFoundException.class);return null;});
        for(String suffix:List.of("","/signature"))mvc.perform(get("/hr-certification/leave/"+id+suffix).with(user(principal(stranger)))).andExpect(role==RoleCode.HR?status().isNotFound():status().isForbidden());
        pendingHr(id);assertThat(ledger()).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(strings={"disabled","locked","password-change","role","credentials","retired","future","expired","version"})
    void currentAccountAndExactAssignmentRechecked(String mode) {
        UUID id=approved(),token=hrToken(id);var before=ledger();
        switch(mode){
            case "disabled" -> jdbc.update("UPDATE user_accounts SET enabled=false WHERE id=?",hrUser.getId());
            case "locked" -> jdbc.update("UPDATE user_accounts SET account_locked=true WHERE id=?",hrUser.getId());
            case "password-change" -> jdbc.update("UPDATE user_accounts SET password_change_required=true WHERE id=?",hrUser.getId());
            case "role" -> jdbc.update("DELETE FROM user_roles WHERE user_id=?",hrUser.getId());
            case "credentials" -> jdbc.update("UPDATE user_accounts SET credentials_version=credentials_version+1 WHERE id=?",hrUser.getId());
            case "retired" -> jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",hrAssignment);
            case "future" -> jdbc.update("UPDATE signing_authorities SET effective_from='2026-10-01' WHERE id=?",hrAssignment);
            case "expired" -> jdbc.update("UPDATE signing_authorities SET effective_to='2026-08-31' WHERE id=?",hrAssignment);
            case "version" -> jdbc.update("UPDATE signing_authorities SET version=version+1 WHERE id=?",hrAssignment);
        }
        assertThatThrownBy(()->finish(id,token)).isInstanceOf(AccessDeniedException.class);pendingHr(id);assertThat(ledger()).isEqualTo(before);
    }
    @Test void forgedApplicationAndChallengeIdsAndWrongStateDenied(){
        UUID id=approved(),token=hrToken(id);UUID second=anotherApproved();var before=ledger();
        assertThatThrownBy(()->finish(second,token)).isInstanceOf(FoundationValidationException.class);
        assertThatThrownBy(()->finish(id,UUID.randomUUID())).isInstanceOf(FoundationValidationException.class);
        assertThatThrownBy(()->finish(UUID.randomUUID(),token)).isInstanceOf(MasterDataNotFoundException.class);
        UUID draft=draft();as(hrUser,()->{assertThatThrownBy(()->certification.get(draft)).isInstanceOf(MasterDataNotFoundException.class);return null;});
        pendingHr(id);pendingHr(second);assertThat(ledger()).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(strings={"wrong-password","empty-password","empty-image","wrong-type","oversize"})
    void invalidPasswordAndSignatureLeaveNoWrites(String mode) {
        UUID id=approved(),token=hrToken(id);var before=ledger();
        String password=mode.equals("wrong-password")?"Wrong fictional password":mode.equals("empty-password")?"":PASSWORD;
        byte[] image=mode.equals("empty-image")?new byte[0]:mode.equals("oversize")?new byte[102401]:png();
        assertThatThrownBy(()->as(hrUser,()->hrSigning.commit(id,token,password,image,mode.equals("wrong-type")?"image/jpeg":"image/png"))).isInstanceOf(FoundationValidationException.class);
        pendingHr(id);assertThat(ledger()).isEqualTo(before);
    }
    @Test void expiredAndStaleSigningSessionsBlocked() {
        UUID id=approved(),token=hrToken(id),expired=UUID.randomUUID();
        as(hrUser,()->{assertThatThrownBy(()->hrSigning.prepare(id,0)).isInstanceOf(MasterDataConflictException.class);return null;});
        jdbc.update("INSERT INTO leave_hr_challenges SELECT ?,application_id,revision,application_version,actor_id,credentials_version,calculation,calculation_hash,created_at-interval '1 day',expires_at-interval '1 day' FROM leave_hr_challenges WHERE id=?",expired,token);
        assertThatThrownBy(()->finish(id,expired)).isInstanceOf(MasterDataConflictException.class);pendingHr(id);
    }
    @ParameterizedTest @ValueSource(strings={"0.000","0.250","14.250"})
    void currentSufficientBalanceAndExactZero(String remainder) {
        UUID id=approved();BigDecimal debit=new BigDecimal("14.250").subtract(new BigDecimal(remainder));if(debit.signum()>0)adjust(debit.toPlainString(),true);
        finish(id,hrToken(id));assertThat(as(hr,()->credits.balance(accountId(),LocalDate.of(2026,9,1)))).isEqualByComparingTo(remainder);assertThat(deductions(id)).isEqualTo(1);
    }
    @Test void insufficientBalanceAfterApprovalFinalizesUnpaidWithoutClamping(){
        UUID id=approved();adjust("14.500",true);var before=ledger();
        finish(id,hrToken(id));assertThat(statusOf(id)).isEqualTo(ApplicationStatus.FINALIZED);assertThat(deductions(id)).isZero();assertThat(ledger()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT days_without_pay FROM leave_hr_certifications WHERE application_id=?",BigDecimal.class,id)).isEqualByComparingTo("1");
        assertThat(as(hr,()->credits.balance(accountId(),LocalDate.of(2026,9,1)))).isEqualByComparingTo("0.750");
    }
    @ParameterizedTest @ValueSource(booleans={true,false})
    void balanceChangedAfterSigningReviewRequiresNewSignature(boolean debit){
        UUID id=approved(),token=hrToken(id);adjust("0.250",debit);var before=ledger();
        assertThatThrownBy(()->finish(id,token)).isInstanceOf(MasterDataConflictException.class);pendingHr(id);assertThat(ledger()).isEqualTo(before);
        finish(id,hrToken(id));assertThat(deductions(id)).isEqualTo(1);
    }
    @ParameterizedTest @ValueSource(strings={"compressed","half-day","holiday","schedule-change"})
    void finalCalculationUsesCurrentSchedulesAndCalendar(String mode){
        if(mode.equals("compressed"))newSchedule(compressed());
        if(mode.equals("holiday")){holiday(DAY.plusDays(1));renew();}
        var f=form();if(mode.equals("half-day")){f.setPartialDate(DAY);f.setPartialFraction(new BigDecimal("0.500"));}
        if(mode.equals("holiday"))f.setEndDate(DAY.plusDays(1));
        executiveAssignment=executive(AuthorityType.MAYOR);executiveUser=users.findById(jdbc.queryForObject("SELECT user_id FROM signing_authorities WHERE id=?",UUID.class,executiveAssignment)).orElseThrow();
        UUID id=as(applicant,()->app.save(null,f));resubmit(id);commit(id,token(id,HeadDecision.FOR_APPROVAL));hrUser=account(RoleCode.HR);
        hrAssignment=authority(AuthorityType.HR_CERTIFIER,hrUser,employee.getDepartment().getId(),START,null);
        as(executiveUser,()->decisions.commit(id,decisionToken(id,AuthorityDecision.APPROVE),PASSWORD,png(),"image/png"));
        var submitted=as(applicant,()->app.get(id).getEstimatedCharge());if(mode.equals("schedule-change"))newSchedule(compressed());
        if(mode.equals("schedule-change")){
            assertThatThrownBy(()->hrToken(id)).isInstanceOf(FoundationValidationException.class).hasMessageContaining("facts changed");
            pendingHr(id);assertThat(as(applicant,()->app.get(id).getEstimatedCharge())).isEqualByComparingTo(submitted);return;
        }
        finish(id,hrToken(id));var charge=jdbc.queryForObject("SELECT certified_charge FROM leave_hr_certifications WHERE application_id=?",BigDecimal.class,id);
        assertThat(charge).isEqualByComparingTo(mode.equals("half-day")?"0.500":mode.equals("compressed")||mode.equals("schedule-change")?"1.250":"1.000");
        if(mode.equals("schedule-change"))assertThat(charge).isNotEqualByComparingTo(submitted);
        assertThat(as(applicant,()->app.get(id).getEstimatedCharge())).isEqualByComparingTo(submitted);
    }
    @ParameterizedTest @ValueSource(strings={"missing-schedule","unconfirmed","calendar-change","revoked-readiness","inactive-type"})
    void missingOrUnsupportedCurrentFactsBlock(String mode){
        UUID id=approved();
        switch(mode){
            case "missing-schedule" -> jdbc.update("UPDATE employee_schedule_assignments SET active=false WHERE employee_id=?",employee.getId());
            case "unconfirmed" -> {var f=standard();f.setKind(gov.lgu.hrmis.work.schedule.ScheduleKind.UNCONFIRMED);newSchedule(f);}
            case "calendar-change" -> holiday(DAY);
            case "revoked-readiness" -> jdbc.update("UPDATE leave_intake_clearances SET active=false WHERE employee_id=?",employee.getId());
            case "inactive-type" -> jdbc.update("UPDATE leave_types SET active=false WHERE id=?",type());
        }
        try{assertThatThrownBy(()->hrToken(id)).isInstanceOf(FoundationValidationException.class);pendingHr(id);}
        finally{if(mode.equals("inactive-type"))jdbc.update("UPDATE leave_types SET active=true WHERE id=?",type());}
    }
    @Test void changedApprovedDayAllocationBlocksAfterCalendarReverification(){
        UUID id=approved();holiday(DAY);renew();assertThatThrownBy(()->hrToken(id)).isInstanceOf(FoundationValidationException.class);pendingHr(id);
    }
    @ParameterizedTest @ValueSource(strings={"unpaid","others"})
    void uncertainPayPolicyBlocks(String mode){
        UUID id=approved();
        // Simulate a pre-F03 approved record. Test-only trigger changes and data
        // changes are rolled back; production append-only protections remain.
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx->{
            tx.setRollbackOnly();
            jdbc.execute("ALTER TABLE leave_authority_decisions DISABLE TRIGGER immutable");
            jdbc.execute("ALTER TABLE leave_authority_challenges DISABLE TRIGGER immutable");
            String values="allocation_mode='LEGACY',"+(mode.equals("unpaid")?"days_with_pay=0.500,days_without_pay=0.500":"days_with_pay=1,days_without_pay=0,other_particulars='Fictional uncertain category'");
            jdbc.update("UPDATE leave_authority_decisions SET "+values+" WHERE application_id=?",id);
            jdbc.update("UPDATE leave_authority_challenges SET "+values+" WHERE application_id=?",id);
            assertThatThrownBy(()->hrToken(id)).isInstanceOf(FoundationValidationException.class).hasMessageContaining("Unpaid or other approval particulars");
        });
        pendingHr(id);
    }
    @Test void missingAccountAtCommitRollsBack(){
        UUID id=approved(),token=hrToken(id);var before=ledger();
        org.mockito.Mockito.doReturn(Optional.empty()).when(accountRepository).findByEmployeeIdAndLeaveTypeId(employee.getId(),type());
        try{assertThatThrownBy(()->finish(id,token)).isInstanceOf(FoundationValidationException.class);pendingHr(id);assertThat(ledger()).isEqualTo(before);}
        finally{org.mockito.Mockito.reset(accountRepository);}
    }
    @Test void ledgerServiceRejectsMismatchedAccountAndCannotPostOrphanDeduction(){
        UUID id=approved();var before=ledger();var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        as(hrUser,()->{
            assertThatThrownBy(()->tx.execute(s->credits.finalizeDeduction(id,accountId(),UUID.randomUUID(),type(),BigDecimal.ONE))).isInstanceOf(FoundationValidationException.class);
            assertThatThrownBy(()->tx.execute(s->credits.finalizeDeduction(id,accountId(),employee.getId(),UUID.randomUUID(),BigDecimal.ONE))).isInstanceOf(FoundationValidationException.class);
            assertThatThrownBy(()->tx.execute(s->credits.finalizeDeduction(id,accountId(),employee.getId(),type(),BigDecimal.ONE))).isInstanceOfAny(DataIntegrityViolationException.class,org.springframework.transaction.TransactionSystemException.class);return null;
        });pendingHr(id);assertThat(ledger()).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(strings={"ledger","ledger-audit","final-audit","evidence","event"})
    void injectedFailureRollsBackDeductionEvidenceStateAndAudit(String mode){
        UUID id=approved(),token=hrToken(id);var before=ledger();
        String table=mode.equals("ledger")?"leave_transactions":mode.endsWith("audit")?"audit_logs":mode.equals("evidence")?"leave_hr_certifications":"leave_application_events";
        String condition=switch(mode){case "ledger"->"source<>'HR_FINALIZATION'";case "ledger-audit"->"action<>'FINALIZATION_DEDUCTION'";case "final-audit","event"->"action<>'HR_CERTIFIED_FINALIZED'";default->"false";};
        jdbc.execute("ALTER TABLE "+table+" ADD CONSTRAINT hr_injected_failure CHECK("+condition+") NOT VALID");
        try{assertThatThrownBy(()->finish(id,token)).isInstanceOf(DataIntegrityViolationException.class);}
        finally{jdbc.execute("ALTER TABLE "+table+" DROP CONSTRAINT hr_injected_failure");}
        pendingHr(id);assertThat(ledger()).isEqualTo(before);finish(id,token);assertThat(deductions(id)).isEqualTo(1);
    }
    UUID racingFinish(UUID id,UUID token){try{return finish(id,token);}catch(ConcurrencyFailureException|MasterDataConflictException|FoundationValidationException e){return null;}}
    @Test void concurrentFinalizationsAndDoubleClickPostOnce()throws Exception {
        UUID id=approved(),one=hrToken(id),two=hrToken(id);
        var results=parallel(()->racingFinish(id,one),()->racingFinish(id,two));assertThat(results.stream().filter(Objects::nonNull).count()).isEqualTo(1);
        assertThat(deductions(id)).isEqualTo(1);assertThat(count("leave_hr_certifications",id)).isEqualTo(1);assertThat(statusOf(id)).isEqualTo(ApplicationStatus.FINALIZED);
    }
    @Test void twoApplicationsContendForLastCredits()throws Exception {
        UUID one=approved(),two=anotherApproved();adjust("14.250",true);UUID first=hrToken(one),second=hrToken(two);
        var results=parallel(()->racingFinish(one,first),()->racingFinish(two,second));assertThat(results.stream().filter(Objects::nonNull).count()).isEqualTo(1);
        assertThat(deductions(one)+deductions(two)).isEqualTo(1);assertThat(as(hr,()->credits.balance(accountId(),LocalDate.of(2026,9,1)))).isEqualByComparingTo("0.000");
    }
    @Test void concurrentBalanceAdjustmentIsSerializedOrForcesReview()throws Exception {
        UUID id=approved(),token=hrToken(id);
        var result=parallel(()->racingFinish(id,token),()->{try{adjust("0.250",true);return accountId();}catch(ConcurrencyFailureException e){return null;}});
        if(result.getFirst()==null)pendingHr(id);else assertThat(deductions(id)).isEqualTo(1);
        var expected=new BigDecimal("15.250").subtract(result.getFirst()==null?BigDecimal.ZERO:BigDecimal.ONE).subtract(result.get(1)==null?BigDecimal.ZERO:new BigDecimal("0.250"));
        assertThat(as(hr,()->credits.balance(accountId(),LocalDate.of(2026,9,1)))).isEqualByComparingTo(expected);
    }
    @Test void concurrentAuthorityRetirementCannotProducePartialFinalization()throws Exception {
        UUID id=approved(),token=hrToken(id);var saved=as(admin,()->authorities.get(hrAssignment));var f=new AuthorityForm();
        f.setVersion(saved.version());f.setAuthorityType(AuthorityType.HR_CERTIFIER);f.setUserId(hrUser.getId());f.setDepartmentId(saved.departmentId());f.setEffectiveFrom(saved.effectiveFrom());f.setActive(false);
        var result=parallel(()->{try{return racingFinish(id,token);}catch(AccessDeniedException e){return null;}},()->{try{return as(admin,()->authorities.save(hrAssignment,f));}catch(ConcurrencyFailureException e){return null;}});
        if(result.getFirst()==null)pendingHr(id);else{assertThat(deductions(id)).isEqualTo(1);assertThat(statusOf(id)).isEqualTo(ApplicationStatus.FINALIZED);}
    }
    @Test void adjustmentCommittedAfterSnapshotBeforeAccountLockCannotSpendStaleBalance()throws Exception {
        UUID id=approved(),token=hrToken(id),account=accountId();
        var arrived=new java.util.concurrent.CountDownLatch(1);var changed=new java.util.concurrent.CountDownLatch(1);
        var once=new java.util.concurrent.atomic.AtomicBoolean();
        var delegate=org.mockito.Mockito.mockingDetails(accountRepository).getMockCreationSettings().getDefaultAnswer();
        org.mockito.Mockito.doAnswer(invocation->{
            if(once.compareAndSet(false,true)){
                arrived.countDown();if(!changed.await(15,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Adjustment did not complete");
            }
            return delegate.answer(invocation);
        }).when(accountRepository).lockForPosting(account);
        try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
            var finalizer=pool.submit(()->racingFinish(id,token));
            assertThat(arrived.await(15,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try{adjust("14.500",true);}finally{changed.countDown();}
            assertThat(finalizer.get(15,java.util.concurrent.TimeUnit.SECONDS)).isNull();
        }finally{changed.countDown();org.mockito.Mockito.reset(accountRepository);}
        pendingHr(id);assertThat(as(hr,()->credits.balance(account,LocalDate.of(2026,9,1)))).isEqualByComparingTo("0.750");
    }
    @Test void finalizedEvidenceAndOldLedgerRemainImmutableAfterConfigurationChanges(){
        UUID id=approved();finish(id,hrToken(id));var ledger=ledger();String evidence=jdbc.queryForObject("SELECT row_to_json(h)::text FROM leave_hr_certifications h WHERE application_id=?",String.class,id);
        jdbc.update("UPDATE employees SET first_name='Changed',salary=999 WHERE id=?",employee.getId());newSchedule(compressed());holiday(DAY.plusDays(2));
        jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",hrAssignment);
        assertThat(jdbc.queryForObject("SELECT row_to_json(h)::text FROM leave_hr_certifications h WHERE application_id=?",String.class,id)).isEqualTo(evidence);
        assertThat(as(hrUser,()->certification.certification(id))).isNotNull();
        for(String table:List.of("leave_hr_certifications","leave_hr_challenges")){
            assertThatThrownBy(()->jdbc.update("DELETE FROM "+table+" WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(()->jdbc.execute("TRUNCATE "+table+" CASCADE")).isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThatThrownBy(()->jdbc.update("UPDATE leave_hr_certifications SET certified_charge=2 WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE leave_transactions SET amount=2 WHERE source='HR_FINALIZATION' AND reference=?",id.toString())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET status='PENDING_HR_CERTIFICATION' WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);assertThat(ledger()).isEqualTo(ledger);
    }
    @Test void unsignedFinalizedTransitionAndDuplicateDeductionRejected(){
        UUID id=approved();assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET status='FINALIZED',version=version+1 WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);pendingHr(id);
        finish(id,hrToken(id));assertThatThrownBy(()->jdbc.update("INSERT INTO leave_transactions SELECT gen_random_uuid(),leave_account_id,transaction_type,amount,effective_date,source,reference,created_by,created_at,remarks,compensates_id FROM leave_transactions WHERE source='HR_FINALIZATION' AND reference=?",id.toString())).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(deductions(id)).isEqualTo(1);
    }
    @Test void csrfAndForgedAuthoritativeFieldsCannotChangeCertifiedPosting()throws Exception {
        UUID id=approved();String version=Long.toString(as(hrUser,()->certification.get(id).getVersion()));
        mvc.perform(post("/hr-certification/leave/"+id+"/sign").with(user(principal(hrUser))).param("version",version)).andExpect(status().isForbidden());
        var result=mvc.perform(post("/hr-certification/leave/"+id+"/sign").with(user(principal(hrUser))).with(csrf()).param("version",version)
            .param("actorId",applicant.getId().toString()).param("balance","999999").param("finalCharge","0.001").param("status","FINALIZED").param("routeId",UUID.randomUUID().toString()))
            .andExpect(status().isOk()).andReturn();UUID token=(UUID)result.getModelAndView().getModel().get("challenge");
        mvc.perform(multipart("/hr-certification/leave/"+id+"/finalize").file(new MockMultipartFile("signature","signature.png","image/png",png())).with(user(principal(hrUser))).param("challenge",token.toString()).param("currentPassword",PASSWORD)).andExpect(status().isForbidden());
        for(int i=0;i<2;i++)mvc.perform(multipart("/hr-certification/leave/"+id+"/finalize").file(new MockMultipartFile("signature","signature.png","image/png",png())).with(user(principal(hrUser))).with(csrf())
            .param("challenge",token.toString()).param("currentPassword",PASSWORD).param("finalCharge","0.001").param("ledgerReference","forged").param("signatureOwner",applicant.getId().toString()))
            .andExpect(i==0?status().is3xxRedirection():status().isConflict());
        assertThat(jdbc.queryForObject("SELECT certified_charge FROM leave_hr_certifications WHERE application_id=?",BigDecimal.class,id)).isEqualByComparingTo("1.000");
        assertThat(deductions(id)).isEqualTo(1);
    }

}
