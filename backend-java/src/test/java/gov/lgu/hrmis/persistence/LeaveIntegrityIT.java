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

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(LeaveIntegrityIT.FixedTime.class)
class LeaveIntegrityIT extends WorkIntegrationSupport {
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


    @Autowired LeaveTypeService typeService;
    @BeforeEach void sickBalance(){
        var f=new OpeningBalanceForm();f.setEmployeeId(employee.getId());f.setLeaveTypeId(leaveTypes.findByCode("SL").orElseThrow().getId());
        f.setAmount(new BigDecimal("15.250"));f.setEffectiveDate(LocalDate.of(2026,6,30));f.setVerified(true);f.setSource("FICTIONAL");f.setReference(unique());
        as(hr,()->credits.initialize(f));
    }
    ApplicationForm request(String code,LocalDate start,LocalDate end,boolean partial){
        var f=form();f.setLeaveTypeId(leaveTypes.findByCode(code).orElseThrow().getId());f.setStartDate(start);f.setEndDate(end);
        if(code.equals("SL")){f.setDetailKind(DetailKind.OUT_PATIENT);f.setLocation(null);f.setIllness("Fictional illness");}
        if(partial){f.setPartialDate(start);f.setPartialFraction(new BigDecimal("0.500"));}
        return f;
    }
    UUID pending(ApplicationForm form){
        if(executiveUser==null){
            executiveAssignment=executive(AuthorityType.MAYOR);
            executiveUser=users.findById(jdbc.queryForObject("SELECT user_id FROM signing_authorities WHERE id=?",UUID.class,executiveAssignment)).orElseThrow();
            hrUser=account(RoleCode.HR);hrAssignment=authority(AuthorityType.HR_CERTIFIER,hrUser,employee.getDepartment().getId(),START,null);
        }
        UUID id=as(applicant,()->app.save(null,form));resubmit(id);commit(id,token(id,HeadDecision.FOR_APPROVAL));
        as(executiveUser,()->decisions.commit(id,decisionToken(id,AuthorityDecision.APPROVE),PASSWORD,png(),"image/png"));return id;
    }
    void conflict(UUID one,UUID two){
        finish(one,hrToken(one));var before=ledger();
        assertThatThrownBy(()->hrToken(two)).isInstanceOf(FoundationValidationException.class).hasMessageContaining("conflict");
        pendingHr(two);assertThat(deductions(one)).isEqualTo(1);assertThat(ledger()).isEqualTo(before);
    }
    @ParameterizedTest @CsvSource({"VL,VL","SL,SL","VL,SL","SL,VL"})
    void sameDateWithAmpleCreditsConflictsAcrossTypes(String first,String second){
        conflict(pending(request(first,DAY,DAY,false)),pending(request(second,DAY,DAY,false)));
    }
    @Test void overlappingMultiDayRangesConflict(){
        conflict(pending(request("VL",DAY,DAY.plusDays(2),false)),pending(request("VL",DAY.plusDays(2),DAY.plusDays(3),false)));
    }
    @Test void adjacentRangesCanBothFinalize(){
        UUID one=pending(request("VL",DAY,DAY,false)),two=pending(request("VL",DAY.plusDays(1),DAY.plusDays(1),false));
        finish(one,hrToken(one));finish(two,hrToken(two));assertThat(deductions(one)+deductions(two)).isEqualTo(2);
    }
    @ParameterizedTest @CsvSource({"false,true","true,false","true,true"})
    void sameDatePartialRequestsFailClosed(boolean first,boolean second){
        conflict(pending(request("VL",DAY,DAY,first)),pending(request("VL",DAY,DAY,second)));
    }
    @Test void finalizedConflictBlocksSubmissionButNotDraftEditing(){
        UUID one=pending(form());finish(one,hrToken(one));UUID draft=draft();
        assertThat(as(applicant,()->app.preview(draft).blockers())).anyMatch(s->s.contains("conflict"));
        assertThatThrownBy(()->resubmit(draft)).isInstanceOf(FoundationValidationException.class);
        var changed=form();changed.setVersion(as(applicant,()->app.get(draft).getVersion()));changed.setStartDate(DAY.plusDays(1));changed.setEndDate(DAY.plusDays(1));
        as(applicant,()->app.save(draft,changed));resubmit(draft);
        assertThat(statusOf(draft)).isEqualTo(ApplicationStatus.PENDING_DEPARTMENT_HEAD);
    }
    UUID tryFinish(UUID id,UUID token){try{return finish(id,token);}catch(org.springframework.dao.DataAccessException|MasterDataConflictException|FoundationValidationException e){return null;}}
    @ParameterizedTest @ValueSource(strings={"VL","SL"})
    void concurrentConflictingFinalizationsCommitAtMostOnce(String second)throws Exception{
        UUID one=pending(request("VL",DAY,DAY,false)),two=pending(request(second,DAY,DAY,false));
        UUID t1=hrToken(one),t2=hrToken(two);
        var results=parallel(()->tryFinish(one,t1),()->tryFinish(two,t2));
        assertThat(results.stream().filter(Objects::nonNull).count()).isEqualTo(1);
        assertThat(deductions(one)+deductions(two)).isEqualTo(1);
        UUID winner=results.stream().filter(Objects::nonNull).findFirst().orElseThrow();
        assertThat(count("leave_hr_certifications",winner)).isEqualTo(1);
        assertThatThrownBy(()->finish(winner,winner.equals(one)?t1:t2)).isInstanceOf(RuntimeException.class);
        assertThat(deductions(one)+deductions(two)).isEqualTo(1);
    }
    @Test void failedFinalizationDoesNotReserveAndRetryCannotDoublePost(){
        UUID one=pending(form()),two=pending(form()),token=hrToken(one);var before=ledger();
        long guard=jdbc.queryForObject("SELECT revision FROM employee_leave_absence_guards WHERE employee_id=?",Long.class,employee.getId());
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT integrity_failure CHECK(action<>'HR_CERTIFIED_FINALIZED') NOT VALID");
        try{assertThatThrownBy(()->finish(one,token)).isInstanceOf(DataIntegrityViolationException.class);}
        finally{jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT integrity_failure");}
        assertThat(ledger()).isEqualTo(before);pendingHr(one);
        assertThat(jdbc.queryForObject("SELECT revision FROM employee_leave_absence_guards WHERE employee_id=?",Long.class,employee.getId())).isEqualTo(guard);
        finish(two,hrToken(two));assertThatThrownBy(()->finish(one,token)).isInstanceOf(RuntimeException.class);
        assertThat(deductions(one)).isZero();assertThat(deductions(two)).isEqualTo(1);
    }
    @Test void differentEmployeesCanFinalizeSameDates(){
        UUID first=pending(form());finish(first,hrToken(first));
        // New independent fictional employee with its own accounts and scoped routes.
        fixtures();intake();sickBalance();executiveUser=null;hrUser=null;
        UUID second=pending(form());finish(second,hrToken(second));
        assertThat(deductions(first)).isEqualTo(1);assertThat(deductions(second)).isEqualTo(1);
    }
    @ParameterizedTest @ValueSource(strings={"department","position","leaveName","employee","salary","details","balance"})
    void changedReviewedFactsRejectOldSignatureWithoutEvidence(String field){
        completeIntakeRoute();
        UUID id=draft();var review=as(applicant,()->applicantSigning.prepareReview(id,app.get(id).getVersion()));
        String changed="Changed fictional "+unique();
        switch(field){
            case "department" -> jdbc.update("UPDATE departments SET name=? WHERE id=?",changed,employee.getDepartment().getId());
            case "position" -> jdbc.update("UPDATE positions SET title=? WHERE id=?",changed,employee.getPosition().getId());
            case "leaveName" -> jdbc.update("UPDATE leave_types SET name=? WHERE id=?",changed,type());
            case "employee" -> jdbc.update("UPDATE employees SET first_name=? WHERE id=?",changed,employee.getId());
            case "salary" -> jdbc.update("UPDATE employees SET salary=31000 WHERE id=?",employee.getId());
            case "details" -> {var f=form();f.setVersion(as(applicant,()->app.get(id).getVersion()));f.setLocation(changed);as(applicant,()->app.save(id,f));}
            case "balance" -> adjust("0.250",false);
            default -> throw new IllegalArgumentException();
        }
        var before=ledger();
        assertThatThrownBy(()->as(applicant,()->applicantSigning.submit(id,review.challenge(),PASSWORD,png(),"image/png"))).isInstanceOf(MasterDataConflictException.class);
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.DRAFT);
        for(String table:List.of("leave_applicant_signatures","leave_submission_revisions","leave_application_routes","leave_application_events"))assertThat(count(table,id)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action IN ('APPLICANT_SIGNED','SUBMITTED')",Long.class,id)).isZero();
        assertThat(ledger()).isEqualTo(before);
        resubmit(id);var saved=as(applicant,()->app.get(id));
        switch(field){
            case "department" -> assertThat(saved.getDepartmentSnapshot()).isEqualTo(changed);
            case "position" -> assertThat(saved.getPositionSnapshot()).isEqualTo(changed);
            case "leaveName" -> assertThat(saved.getLeaveNameSnapshot()).isEqualTo(changed);
            case "employee" -> assertThat(saved.getFirstNameSnapshot()).isEqualTo(changed);
            case "salary" -> assertThat(saved.getSalarySnapshot()).isEqualByComparingTo("31000");
            case "details" -> assertThat(saved.getLocation()).isEqualTo(changed);
        }
    }
    @Test void unchangedReviewSignsAndSubmittedHistorySurvivesLaterRenames(){
        completeIntakeRoute();
        UUID id=draft();var review=as(applicant,()->applicantSigning.prepareReview(id,app.get(id).getVersion()));
        var second=as(applicant,()->applicantSigning.prepareReview(id,app.get(id).getVersion()));
        assertThat(review.facts()).isEqualTo(second.facts());
        assertThat(jdbc.queryForObject("SELECT review_snapshot::text FROM leave_signing_challenges WHERE id=?",String.class,review.challenge())).contains("positionId","department","preview","commutation");
        as(applicant,()->applicantSigning.submit(id,review.challenge(),PASSWORD,png(),"image/png"));
        String history=jdbc.queryForObject("SELECT facts::text FROM leave_submission_revisions WHERE application_id=?",String.class,id);
        jdbc.update("UPDATE positions SET title='Later fictional title' WHERE id=?",employee.getPosition().getId());
        assertThat(jdbc.queryForObject("SELECT facts::text FROM leave_submission_revisions WHERE application_id=?",String.class,id)).isEqualTo(history);
        assertThat(count("leave_applicant_signatures",id)).isEqualTo(1);
    }
    @Test void verifiedLeaveCodeCannotChangeBehindReview(){
        completeIntakeRoute();
        UUID id=draft();var review=as(applicant,()->applicantSigning.prepareReview(id,app.get(id).getVersion()));
        var saved=as(admin,()->typeService.get(type()));var form=new LeaveTypeForm();
        form.setCode("OTHER");form.setName(saved.name());form.setCreditBased(true);form.setVersion(saved.version());
        assertThatThrownBy(()->as(admin,()->typeService.save(type(),form))).isInstanceOf(FoundationValidationException.class);
        as(applicant,()->applicantSigning.submit(id,review.challenge(),PASSWORD,png(),"image/png"));
        assertThat(as(applicant,()->app.get(id).getLeaveCodeSnapshot())).isEqualTo("VL");
    }
    @Test void signingPageDisplaysChallengeFacts()throws Exception{
        completeIntakeRoute();
        UUID id=draft();
        mvc.perform(post("/my/leave/{id}/sign",id).with(user(principal(applicant))).with(csrf()).param("version","0"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("Applicant facts for this signature")))
            .andExpect(content().string(containsString("Fictional position"))).andExpect(content().string(containsString("Fictional department")))
            .andExpect(content().string(containsString("Fictional destination")));
    }
    @Test void changedLeaveCodeRejectsOldChallengeWithoutEvidence(){
        completeIntakeRoute();
        UUID typeId=type(),id=draft();
        var review=as(applicant,()->applicantSigning.prepareReview(id,app.get(id).getVersion()));
        var before=ledger();
        // Normal administration forbids this change; also verify fail-closed behavior
        // if a database maintenance operation changes the code behind the review.
        jdbc.update("UPDATE leave_types SET code='OTHER' WHERE id=?",typeId);
        try {
            assertThatThrownBy(()->as(applicant,()->applicantSigning.submit(id,review.challenge(),PASSWORD,png(),"image/png")))
                .isInstanceOf(FoundationValidationException.class);
            assertThat(statusOf(id)).isEqualTo(ApplicationStatus.DRAFT);
            for(String table:List.of("leave_applicant_signatures","leave_submission_revisions","leave_application_routes","leave_application_events"))assertThat(count(table,id)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action IN ('APPLICANT_SIGNED','SUBMITTED')",Long.class,id)).isZero();
            assertThat(ledger()).isEqualTo(before);
        } finally { jdbc.update("UPDATE leave_types SET code='VL' WHERE id=?",typeId); }
        resubmit(id);
        assertThat(count("leave_applicant_signatures",id)).isEqualTo(1);
    }
}
