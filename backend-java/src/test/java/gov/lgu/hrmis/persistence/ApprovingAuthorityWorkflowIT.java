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

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(ApprovingAuthorityWorkflowIT.FixedTime.class)
class ApprovingAuthorityWorkflowIT extends WorkIntegrationSupport {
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
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    gov.lgu.hrmis.identity.repository.SigningAuthorityRepository authorityRepository;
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
    UUID decide(UUID id,UUID token) { return as(executiveUser,()->decisions.commit(id,token,PASSWORD,png(),"image/png")); }
    void pending(UUID id) {
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_APPROVING_AUTHORITY);
        assertThat(count("leave_authority_decisions",id)).isZero();
        assertThat(count("leave_application_routes",id)).isEqualTo(2);
        assertThat(count("leave_application_events",id)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND (action LIKE 'APPROVING_AUTHORITY_%' OR action='ROUTED_TO_HR_CERTIFIER')",Long.class,id)).isZero();
    }
    @ParameterizedTest @EnumSource(value=AuthorityType.class,names={"MAYOR","VICE_MAYOR"})
    void routedExecutiveApprovesWithImmutableParticularsAndNoLedgerPosting(AuthorityType type)throws Exception {
        UUID id=routed(type,HeadDecision.FOR_APPROVAL),hrRoute=certifier(employee.getDepartment().getId());var before=ledger();
        var f=decision(id,AuthorityDecision.APPROVE);f.setRemarks(null);
        UUID token=as(executiveUser,()->decisions.prepare(id,f));decide(id,token);
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_HR_CERTIFICATION);
        var evidence=jdbc.queryForMap("SELECT * FROM leave_authority_decisions WHERE application_id=?",id);
        assertThat(evidence.get("action")).isEqualTo("APPROVE");assertThat(evidence.get("authority_type")).isEqualTo(type.name());
        assertThat(evidence.get("days_with_pay")).isNull();assertThat(evidence.get("days_without_pay")).isNull();assertThat(evidence.get("allocation_mode")).isEqualTo("HR_DERIVED");
        assertThat(evidence.get("other_particulars")).isNull();
        assertThat(evidence.get("sha256")).isEqualTo(SignatureImage.hash((byte[])evidence.get("png")));
        assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND stage='HR_CERTIFICATION'",UUID.class,id)).isEqualTo(hrRoute);
        assertThat(as(applicant,()->history.events(id))).extracting(e->e.get("action")).endsWith("APPROVING_AUTHORITY_APPROVED","ROUTED_TO_HR_CERTIFIER");
        assertThat(count("leave_application_events",id)).isEqualTo(6);assertThat(count("leave_authority_decisions",id)).isEqualTo(1);
        assertThat(as(executiveUser,()->executives.inbox())).noneMatch(r->r.get("id").equals(id));
        mvc.perform(get("/my/leave/"+id).with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(containsString("Pending HR Certification")));
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(MasterDataConflictException.class);assertThat(ledger()).isEqualTo(before);
    }
    @ParameterizedTest @EnumSource(value=HeadDecision.class,names={"FOR_APPROVAL","FOR_DISAPPROVAL"})
    void finalDisapprovalNeedsNoHrAndIsTerminal(HeadDecision headDecision)throws Exception {
        UUID id=routed(AuthorityType.VICE_MAYOR,headDecision);var before=ledger();UUID token=decisionToken(id,AuthorityDecision.DISAPPROVE);decide(id,token);
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.DISAPPROVED);assertThat(count("leave_application_routes",id)).isEqualTo(2);
        assertThat(count("leave_application_events",id)).isEqualTo(5);assertThat(count("leave_authority_decisions",id)).isEqualTo(1);
        mvc.perform(get("/my/leave/"+id).with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(containsString("Disapproved"))).andExpect(content().string(containsString("Fictional decision reason")));
        as(applicant,()->{assertThatThrownBy(()->app.save(id,form())).isInstanceOf(MasterDataConflictException.class);
            assertThatThrownBy(()->app.delete(id,app.get(id).getVersion())).isInstanceOf(MasterDataConflictException.class);
            assertThatThrownBy(()->applicantSigning.prepare(id,app.get(id).getVersion())).isInstanceOf(MasterDataConflictException.class);return null;});
        assertThatThrownBy(()->commit(id,token(id,HeadDecision.FOR_APPROVAL))).isInstanceOf(MasterDataConflictException.class);
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(MasterDataConflictException.class);assertThat(ledger()).isEqualTo(before);
    }
    @Test void headRecommendationDoesNotDetermineFinalApproval() {
        UUID id=routed(AuthorityType.MAYOR,HeadDecision.FOR_DISAPPROVAL);certifier(employee.getDepartment().getId());
        decide(id,decisionToken(id,AuthorityDecision.APPROVE));assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_HR_CERTIFICATION);
        assertThat(as(applicant,()->history.events(id))).extracting(e->e.get("action")).contains("DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL","APPROVING_AUTHORITY_APPROVED");
    }
    @ParameterizedTest @EnumSource(value=RoleCode.class,names={"MAYOR","VICE_MAYOR"},mode=EnumSource.Mode.EXCLUDE)
    void unrelatedRolesCannotReadOrAct(RoleCode role)throws Exception {
        UUID id=routed();var other=account(role);
        for(String suffix:List.of("","/signature","/head-signature"))mvc.perform(get("/approving-authority/leave/"+id+suffix).with(user(principal(other)))).andExpect(status().isForbidden());
        as(other,()->{assertThatThrownBy(()->decisions.prepare(id,decision(id,AuthorityDecision.DISAPPROVE))).isInstanceOf(AccessDeniedException.class);return null;});pending(id);
    }
    @ParameterizedTest @EnumSource(value=RoleCode.class,names={"MAYOR","VICE_MAYOR"})
    void nonRoutedExecutiveAndForgedIdDenied(RoleCode role)throws Exception {
        UUID id=routed();var other=account(role);assertThat(as(other,()->executives.inbox())).isEmpty();
        for(String suffix:List.of("","/signature","/head-signature"))mvc.perform(get("/approving-authority/leave/"+id+suffix).with(user(principal(other)))).andExpect(status().isNotFound());
        as(other,()->{assertThatThrownBy(()->decisions.prepare(id,decision(id,AuthorityDecision.DISAPPROVE))).isInstanceOf(MasterDataNotFoundException.class);return null;});
        mvc.perform(get("/approving-authority/leave/"+UUID.randomUUID()).with(user(principal(executiveUser)))).andExpect(status().isNotFound());pending(id);
    }
    @ParameterizedTest @ValueSource(strings={"enabled=false","account_locked=true","password_change_required=true","credentials_version=credentials_version+1"})
    void accountChangesInvalidatePreparedDecision(String change) {
        UUID id=routed(),token=decisionToken(id,AuthorityDecision.DISAPPROVE);
        jdbc.update("UPDATE user_accounts SET "+change+" WHERE id=?",executiveUser.getId());
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(AccessDeniedException.class);pending(id);
    }
    @Test void removedRoleInvalidatesStaleSession() {
        UUID id=routed(),token=decisionToken(id,AuthorityDecision.DISAPPROVE);jdbc.update("DELETE FROM user_roles WHERE user_id=?",executiveUser.getId());
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(AccessDeniedException.class);pending(id);
    }
    @ParameterizedTest @ValueSource(strings={"active=false","effective_from=DATE '2027-01-01'","effective_to=DATE '2026-08-31'","version=version+1"})
    void retiredFutureExpiredOrChangedRoutedAssignmentDenied(String change) {
        UUID id=routed(),token=decisionToken(id,AuthorityDecision.DISAPPROVE);
        jdbc.update("UPDATE signing_authorities SET "+change+" WHERE id=?",executiveAssignment);
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(AccessDeniedException.class);pending(id);
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" ","wrong"})
    void passwordRequiredAndChecked(String password) {
        UUID id=routed(),token=decisionToken(id,AuthorityDecision.DISAPPROVE);
        as(executiveUser,()->{assertThatThrownBy(()->decisions.commit(id,token,password,png(),"image/png")).isInstanceOf(FoundationValidationException.class);return null;});pending(id);
    }
    @ParameterizedTest @ValueSource(strings={"missing","malformed","wrong-type"})
    void freshValidatedSignatureRequired(String mode) {
        UUID id=routed(),token=decisionToken(id,AuthorityDecision.DISAPPROVE);
        byte[] image=mode.equals("missing")?null:mode.equals("malformed")?new byte[]{1,2,3}:png();
        as(executiveUser,()->{assertThatThrownBy(()->decisions.commit(id,token,PASSWORD,image,mode.equals("wrong-type")?"image/jpeg":"image/png")).isInstanceOf(FoundationValidationException.class);return null;});pending(id);
    }
    @ParameterizedTest @ValueSource(strings={"missing","inactive","expired","future","disabled","locked","password-change","role-removed"})
    void unavailableHrRollsBackApprovalAndLedger(String mode) {
        UUID id=routed(),token=decisionToken(id,AuthorityDecision.APPROVE);var before=ledger();
        if(!mode.equals("missing")){
            var user=account(RoleCode.HR);UUID assignment=authority(AuthorityType.HR_CERTIFIER,user,employee.getDepartment().getId(),mode.equals("future")?LocalDate.of(2027,1,1):START,mode.equals("expired")?LocalDate.of(2026,8,31):null);
            switch(mode){
                case "inactive" -> jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",assignment);
                case "disabled" -> jdbc.update("UPDATE user_accounts SET enabled=false WHERE id=?",user.getId());
                case "locked" -> jdbc.update("UPDATE user_accounts SET account_locked=true WHERE id=?",user.getId());
                case "password-change" -> jdbc.update("UPDATE user_accounts SET password_change_required=true WHERE id=?",user.getId());
                case "role-removed" -> jdbc.update("DELETE FROM user_roles WHERE user_id=?",user.getId());
                default -> {}
            }
        }
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(FoundationValidationException.class);pending(id);assertThat(ledger()).isEqualTo(before);
    }
    @Test void scopedHrWinsAndGlobalIsFallback() {
        UUID global=certifier(null),id=routed();decide(id,decisionToken(id,AuthorityDecision.APPROVE));
        assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND stage='HR_CERTIFICATION'",UUID.class,id)).isEqualTo(global);
        UUID scoped=certifier(employee.getDepartment().getId()),next=submitted();commit(next,token(next,HeadDecision.FOR_APPROVAL));decide(next,decisionToken(next,AuthorityDecision.APPROVE));
        assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND stage='HR_CERTIFICATION'",UUID.class,next)).isEqualTo(scoped);
    }
    @Test void ineligibleScopedHrDoesNotFallBackToGlobal() {
        certifier(null);UUID scoped=certifier(employee.getDepartment().getId()),id=routed(),token=decisionToken(id,AuthorityDecision.APPROVE);
        jdbc.update("UPDATE user_accounts SET enabled=false WHERE id=(SELECT user_id FROM signing_authorities WHERE id=?)",scoped);
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(FoundationValidationException.class);pending(id);
    }
    @Test void ambiguousResolverCandidatesFailClosed() {
        UUID id=routed(),assignment=certifier(employee.getDepartment().getId()),token=decisionToken(id,AuthorityDecision.APPROVE);var before=ledger();
        var candidate=authorityRepository.findById(assignment).orElseThrow();
        org.mockito.Mockito.doReturn(List.of(candidate,candidate)).when(authorityRepository)
            .findActiveByTypeAndDepartment(AuthorityType.HR_CERTIFIER,employee.getDepartment().getId(),LocalDate.of(2026,9,1));
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(FoundationValidationException.class);pending(id);assertThat(ledger()).isEqualTo(before);
    }
    @ParameterizedTest @ValueSource(booleans={true,false})
    void authorityRetirementRacesCannotProduceStaleOrPartialDecision(boolean changeHr)throws Exception {
        UUID id=routed(),hrAssignment=certifier(employee.getDepartment().getId()),token=decisionToken(id,AuthorityDecision.APPROVE);
        UUID assignment=changeHr?hrAssignment:executiveAssignment;var before=ledger();var saved=as(admin,()->authorities.get(assignment));
        var f=new AuthorityForm();f.setVersion(saved.version());f.setAuthorityType(saved.authorityType());f.setUserId(saved.userId());
        f.setDepartmentId(saved.departmentId());f.setEffectiveFrom(saved.effectiveFrom());f.setActive(false);
        var results=parallel(
            ()->{try{return decide(id,token);}catch(FoundationValidationException|AccessDeniedException|ConcurrencyFailureException|MasterDataConflictException e){return null;}},
            ()->{try{return as(admin,()->authorities.save(assignment,f));}catch(ConcurrencyFailureException e){return null;}});
        if(results.getFirst()==null)pending(id);
        else {
            assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_HR_CERTIFICATION);
            assertThat(count("leave_authority_decisions",id)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND stage='HR_CERTIFICATION'",UUID.class,id)).isEqualTo(hrAssignment);
        }
        assertThat(ledger()).isEqualTo(before);
    }
    @Test void selfRoutingRequiresAlternateHrCertifier() {
        UUID id=routed();userRoles.saveAndFlush(new UserRole(executiveUser,roles.findByCode(RoleCode.HR).orElseThrow(),null));
        authority(AuthorityType.HR_CERTIFIER,executiveUser,employee.getDepartment().getId(),START,null);
        UUID token=decisionToken(id,AuthorityDecision.APPROVE);
        assertThatThrownBy(()->decide(id,token)).isInstanceOf(FoundationValidationException.class);pending(id);
    }
    @Test void preExecutiveStageHasNoAccessibleRoute() {
        executiveAssignment=executive(AuthorityType.MAYOR);
        executiveUser=users.findById(jdbc.queryForObject("SELECT user_id FROM signing_authorities WHERE id=?",UUID.class,executiveAssignment)).orElseThrow();
        UUID id=submitted();
        as(executiveUser,()->{assertThatThrownBy(()->executives.get(id)).isInstanceOf(MasterDataNotFoundException.class);
            assertThatThrownBy(()->decisions.prepare(id,decision(id,AuthorityDecision.DISAPPROVE))).isInstanceOf(MasterDataNotFoundException.class);return null;});
    }
    @ParameterizedTest @ValueSource(strings={"reason","allocation","approval-on-disapproval","negative","precision","length"})
    void decisionParticularsValidated(String mode) {
        UUID id=routed();var f=decision(id,mode.equals("reason")||mode.equals("approval-on-disapproval")?AuthorityDecision.DISAPPROVE:AuthorityDecision.APPROVE);
        switch(mode){
            case "reason" -> f.setRemarks(" ");
            case "allocation" -> f.setDaysWithPay(BigDecimal.ONE);
            case "approval-on-disapproval" -> f.setDaysWithPay(BigDecimal.ZERO);
            case "negative" -> f.setDaysWithoutPay(new BigDecimal("-1"));
            case "precision" -> f.setDaysWithPay(new BigDecimal("1.0001"));
            case "length" -> f.setRemarks("x".repeat(1001));
        }
        as(executiveUser,()->{assertThatThrownBy(()->decisions.prepare(id,f)).isInstanceOfAny(FoundationValidationException.class,jakarta.validation.ConstraintViolationException.class);return null;});pending(id);
    }
    @ParameterizedTest @ValueSource(strings={"APPROVING_AUTHORITY_APPROVED","ROUTED_TO_HR_CERTIFIER","APPROVING_AUTHORITY_SIGNED","APPROVING_AUTHORITY_DISAPPROVED"})
    void auditFailureRollsBackAllDecisionWrites(String action) {
        UUID id=routed();certifier(employee.getDepartment().getId());
        UUID token=decisionToken(id,action.equals("APPROVING_AUTHORITY_DISAPPROVED")?AuthorityDecision.DISAPPROVE:AuthorityDecision.APPROVE);var before=ledger();
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT authority_audit_failure CHECK(action<>'"+action+"') NOT VALID");
        try{assertThatThrownBy(()->decide(id,token)).isInstanceOf(DataIntegrityViolationException.class);}
        finally{jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT authority_audit_failure");}
        pending(id);assertThat(ledger()).isEqualTo(before);decide(id,token);assertThat(count("leave_authority_decisions",id)).isEqualTo(1);
    }
    @Test void hrRouteDatabaseFailureRollsBackEvidence() {
        UUID id=routed();certifier(employee.getDepartment().getId());UUID token=decisionToken(id,AuthorityDecision.APPROVE);var before=ledger();
        jdbc.execute("ALTER TABLE leave_application_routes ADD CONSTRAINT authority_route_failure CHECK(stage<>'HR_CERTIFICATION') NOT VALID");
        try{assertThatThrownBy(()->decide(id,token)).isInstanceOf(DataIntegrityViolationException.class);}
        finally{jdbc.execute("ALTER TABLE leave_application_routes DROP CONSTRAINT authority_route_failure");}
        pending(id);assertThat(ledger()).isEqualTo(before);
    }
    @ParameterizedTest @CsvSource({"APPROVE,APPROVE","DISAPPROVE,DISAPPROVE","APPROVE,DISAPPROVE"})
    void concurrentFinalDecisionsCommitExactlyOnce(AuthorityDecision first,AuthorityDecision second)throws Exception {
        UUID id=routed();certifier(employee.getDepartment().getId());UUID one=decisionToken(id,first),two=decisionToken(id,second);var before=ledger();
        var outcomes=parallel(()->raceDecision(id,one),()->raceDecision(id,two));
        assertThat(outcomes.stream().filter(Objects::nonNull).count()).isEqualTo(1);
        boolean approved=statusOf(id)==ApplicationStatus.PENDING_HR_CERTIFICATION;
        assertThat(count("leave_authority_decisions",id)).isEqualTo(1);
        assertThat(count("leave_application_routes",id)).isEqualTo(approved?3:2);
        assertThat(count("leave_application_events",id)).isEqualTo(approved?6:5);assertThat(ledger()).isEqualTo(before);
    }
    UUID raceDecision(UUID id,UUID token) {try{return decide(id,token);}catch(ConcurrencyFailureException|MasterDataConflictException e){return null;}}
    @Test void staleVersionWrongAndExpiredChallengeDenied() {
        UUID id=routed();var f=decision(id,AuthorityDecision.DISAPPROVE);f.setVersion(0L);
        as(executiveUser,()->{assertThatThrownBy(()->decisions.prepare(id,f)).isInstanceOf(MasterDataConflictException.class);return null;});
        UUID valid=decisionToken(id,AuthorityDecision.DISAPPROVE),expired=UUID.randomUUID();
        jdbc.update("INSERT INTO leave_authority_challenges SELECT ?,application_id,revision,application_version,actor_id,credentials_version,action,remarks,days_with_pay,days_without_pay,other_particulars,created_at-interval '1 day',expires_at-interval '1 day',allocation_mode FROM leave_authority_challenges WHERE id=?",expired,valid);
        assertThatThrownBy(()->decide(id,expired)).isInstanceOf(MasterDataConflictException.class);
        assertThatThrownBy(()->decide(id,UUID.randomUUID())).isInstanceOf(FoundationValidationException.class);pending(id);
    }
    @Test void csrfEscapingMassAssignmentAndHttpRetry()throws Exception {
        UUID id=routed();var before=ledger();String version=as(applicant,()->app.get(id).getVersion()).toString();
        mvc.perform(post("/approving-authority/leave/"+id+"/sign").with(user(principal(executiveUser))).param("version",version).param("decision","DISAPPROVE")).andExpect(status().isForbidden());
        var response=mvc.perform(post("/approving-authority/leave/"+id+"/sign").with(user(principal(executiveUser))).with(csrf()).param("version",version).param("decision","DISAPPROVE")
            .param("remarks","<script>fictional</script>").param("actorId",applicant.getId().toString()).param("status","PENDING_HR_CERTIFICATION").param("hrCertifierId",applicant.getId().toString()))
            .andExpect(status().isOk()).andExpect(content().string(containsString("&lt;script&gt;fictional&lt;/script&gt;"))).andReturn();
        UUID token=(UUID)response.getModelAndView().getModel().get("challenge");
        mvc.perform(multipart("/approving-authority/leave/"+id+"/commit").file(new MockMultipartFile("signature","signature.png","image/png",png())).param("challenge",token.toString()).param("currentPassword",PASSWORD).with(user(principal(executiveUser)))).andExpect(status().isForbidden());
        for(int attempt=0;attempt<2;attempt++)mvc.perform(multipart("/approving-authority/leave/"+id+"/commit").file(new MockMultipartFile("signature","signature.png","image/png",png()))
            .param("challenge",token.toString()).param("currentPassword",PASSWORD).param("decision","APPROVE").with(user(principal(executiveUser))).with(csrf())).andExpect(attempt==0?status().is3xxRedirection():status().isConflict());
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.DISAPPROVED);assertThat(count("leave_authority_decisions",id)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT after_data::text FROM audit_logs WHERE entity_id=?",String.class,id).toString()).doesNotContain("<script>",PASSWORD);assertThat(ledger()).isEqualTo(before);
    }
    @Test void storedFactsAndEvidenceSurviveConfigurationChanges()throws Exception {
        UUID id=routed(),hrAssignment=certifier(employee.getDepartment().getId());var facts=as(executiveUser,()->executives.facts(id));var preview=as(executiveUser,()->executives.preview(id));
        mvc.perform(get("/approving-authority/leave").with(user(principal(executiveUser)))).andExpect(status().isOk());
        mvc.perform(get("/approving-authority/leave/"+id).with(user(principal(executiveUser)))).andExpect(status().isOk()).andExpect(content().string(containsString("Department Head recommendation")));
        for(String suffix:List.of("/signature","/head-signature"))mvc.perform(get("/approving-authority/leave/"+id+suffix).with(user(principal(executiveUser)))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        decide(id,decisionToken(id,AuthorityDecision.APPROVE));
        var routes=jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_application_routes t WHERE application_id=? ORDER BY id",String.class,id);
        var evidence=jdbc.queryForObject("SELECT row_to_json(t)::text FROM leave_authority_decisions t WHERE application_id=?",String.class,id);
        jdbc.update("UPDATE employees SET first_name='Changed',salary=999 WHERE id=?",employee.getId());
        jdbc.update("UPDATE signing_authorities SET active=false WHERE id IN (?,?,?)",headAssignment,executiveAssignment,hrAssignment);
        jdbc.update("UPDATE employee_schedule_assignments SET active=false WHERE employee_id=?",employee.getId());
        assertThat(as(executiveUser,()->executives.facts(id))).isEqualTo(facts);assertThat(as(executiveUser,()->executives.preview(id))).isEqualTo(preview);
        assertThat(jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_application_routes t WHERE application_id=? ORDER BY id",String.class,id)).isEqualTo(routes);
        assertThat(jdbc.queryForObject("SELECT row_to_json(t)::text FROM leave_authority_decisions t WHERE application_id=?",String.class,id)).isEqualTo(evidence);
        for(String table:List.of("leave_authority_decisions","leave_authority_challenges","leave_head_actions","leave_applicant_signatures","leave_submission_revisions","leave_application_routes","leave_application_events"))
            assertThatThrownBy(()->jdbc.update("DELETE FROM "+table+" WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE leave_authority_decisions SET remarks='tampered' WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET status='PENDING_APPROVING_AUTHORITY' WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @ParameterizedTest @ValueSource(strings={"PENDING_HR_CERTIFICATION","DISAPPROVED"})
    void unsignedDatabaseTransitionRejected(String state) {
        UUID id=routed();
        assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET status=?,version=version+1 WHERE id=?",state,id)).isInstanceOf(DataIntegrityViolationException.class);pending(id);
    }
    @Test void databaseRejectsDuplicateDecisionSignatureEventAndRoute() {
        UUID id=routed();certifier(employee.getDepartment().getId());decide(id,decisionToken(id,AuthorityDecision.APPROVE));
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO leave_authority_decisions(id,application_id,revision,challenge_id,route_id,head_action_id,actor_id,authority_type,action,remarks,
             days_with_pay,days_without_pay,other_particulars,signed_at,png,sha256,width,height)
            SELECT ?,application_id,revision,challenge_id,route_id,head_action_id,actor_id,authority_type,action,remarks,
             days_with_pay,days_without_pay,other_particulars,signed_at,png,sha256,width,height FROM leave_authority_decisions WHERE application_id=?
            """,UUID.randomUUID(),id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO leave_application_routes(application_id,revision,authority_assignment_id,approver_id,department_id,approver_name,authority_version,routed_at,stage,authority_type)
            SELECT application_id,revision,authority_assignment_id,approver_id,department_id,approver_name,authority_version,routed_at,stage,authority_type
            FROM leave_application_routes WHERE application_id=? AND stage='HR_CERTIFICATION'
            """,id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO leave_application_events(application_id,revision,actor_id,occurred_at,action,stage,remarks,authority_decision_id,route_id)
            SELECT application_id,revision,actor_id,occurred_at,action,stage,remarks,authority_decision_id,route_id FROM leave_application_events
            WHERE application_id=? AND action='APPROVING_AUTHORITY_APPROVED'
            """,id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(count("leave_authority_decisions",id)).isEqualTo(1);assertThat(count("leave_application_events",id)).isEqualTo(6);
    }
    @Test void orphanDecisionCannotCommitWithoutStateAndEvent() {
        UUID id=routed(),token=decisionToken(id,AuthorityDecision.DISAPPROVE);byte[] image=png();
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO leave_authority_decisions(id,application_id,revision,challenge_id,route_id,head_action_id,actor_id,authority_type,
             action,remarks,signed_at,png,sha256,width,height)
            SELECT ?,r.application_id,r.revision,c.id,r.id,h.id,c.actor_id,r.authority_type,c.action,c.remarks,c.created_at,?,?,600,200
            FROM leave_application_routes r JOIN leave_head_actions h ON h.application_id=r.application_id AND h.revision=r.revision
            JOIN leave_authority_challenges c ON c.id=? WHERE r.application_id=? AND r.stage='APPROVING_AUTHORITY'
            """,UUID.randomUUID(),image,SignatureImage.hash(image),token,id)).isInstanceOf(DataIntegrityViolationException.class);pending(id);
    }
}
