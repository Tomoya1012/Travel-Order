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

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(DepartmentHeadWorkflowIT.FixedTime.class)
class DepartmentHeadWorkflowIT extends WorkIntegrationSupport {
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
    void pendingWithoutAction(UUID id) {
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_DEPARTMENT_HEAD);
        assertThat(count("leave_head_actions",id)).isZero();assertThat(count("leave_application_routes",id)).isEqualTo(1);
        assertThat(count("leave_application_events",id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action LIKE 'DEPARTMENT_HEAD_%'",Long.class,id)).isZero();
    }

    @ParameterizedTest @EnumSource(value=AuthorityType.class,names={"MAYOR","VICE_MAYOR"})
    void positiveRecommendationRoutesEachConfiguredExecutiveWithoutPosting(AuthorityType type)throws Exception {
        UUID executive=executive(type),id=submitted();var before=ledger();var preview=as(applicant,()->app.preview(id));
        UUID token=as(head,()->signing.prepare(id,action(id,HeadDecision.FOR_APPROVAL,null)));commit(id,token);
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_APPROVING_AUTHORITY);
        assertThat(count("leave_head_actions",id)).isEqualTo(1);assertThat(count("leave_application_events",id)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND stage='APPROVING_AUTHORITY'",UUID.class,id)).isEqualTo(executive);
        assertThat(jdbc.queryForObject("SELECT authority_type FROM leave_application_routes WHERE application_id=? AND stage='APPROVING_AUTHORITY'",String.class,id)).isEqualTo(type.name());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='DEPARTMENT_HEAD_SIGNED'",Long.class,id)).isEqualTo(1);
        assertThat(as(applicant,()->app.preview(id))).isEqualTo(preview);assertThat(ledger()).isEqualTo(before);
        assertThat(as(head,()->heads.inbox())).noneMatch(r->r.get("id").equals(id));
        mvc.perform(get("/my/leave/"+id).with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(containsString("Pending Approving Authority")));
        as(applicant,()->{assertThatThrownBy(()->app.save(id,form())).isInstanceOf(MasterDataConflictException.class);return null;});
        assertThatThrownBy(()->commit(id,token)).isInstanceOf(MasterDataConflictException.class);
        assertThat(count("leave_head_actions",id)).isEqualTo(1);
    }
    @Test void negativeRecommendationIsNotFinalDisapproval() {
        executive(AuthorityType.MAYOR);UUID id=submitted();var before=ledger();commit(id,token(id,HeadDecision.FOR_DISAPPROVAL));
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_APPROVING_AUTHORITY);
        assertThat(as(applicant,()->history.events(id))).anyMatch(e->e.get("action").equals("DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL"));
        assertThat(jdbc.queryForObject("SELECT action FROM leave_head_actions WHERE application_id=?",String.class,id)).isEqualTo("FOR_DISAPPROVAL");
        assertThat(ledger()).isEqualTo(before);
    }
    @Test void inboxDetailAndApplicantSignatureAreRoutedAndHistorical()throws Exception {
        UUID id=submitted();var original=as(head,()->heads.facts(id));var preview=as(head,()->heads.preview(id));
        jdbc.update("UPDATE employees SET first_name='Changed',salary=999 WHERE id=?",employee.getId());
        jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",headAssignment);
        jdbc.update("UPDATE employee_schedule_assignments SET active=false WHERE employee_id=?",employee.getId());
        assertThat(as(head,()->heads.facts(id))).isEqualTo(original);assertThat(as(head,()->heads.preview(id))).isEqualTo(preview);
        mvc.perform(get("/department-head/leave").with(user(principal(head)))).andExpect(status().isOk()).andExpect(content().string(containsString(as(applicant,()->app.get(id).getReference()))));
        mvc.perform(get("/department-head/leave/"+id).with(user(principal(head)))).andExpect(status().isOk()).andExpect(content().string(containsString("Calculation at submission")));
        mvc.perform(get("/department-head/leave/"+id+"/signature").with(user(principal(head)))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        commit(id,token(id,HeadDecision.RETURN_FOR_CORRECTION)); // Frozen route remains authoritative after assignment retirement.
    }
    @ParameterizedTest @EnumSource(value=RoleCode.class,names="DEPARTMENT_HEAD",mode=EnumSource.Mode.EXCLUDE)
    void genericOtherRolesCannotReadOrAct(RoleCode role)throws Exception {
        UUID id=submitted();var other=account(role);var form=action(id,HeadDecision.FOR_APPROVAL,null);
        mvc.perform(get("/department-head/leave/"+id).with(user(principal(other)))).andExpect(status().isForbidden());
        mvc.perform(post("/department-head/leave/"+id+"/sign").with(user(principal(other))).with(csrf()).param("version","1").param("decision","FOR_APPROVAL")).andExpect(status().isForbidden());
        as(other,()->{assertThatThrownBy(()->signing.prepare(id,form)).isInstanceOf(AccessDeniedException.class);return null;});pendingWithoutAction(id);
    }
    @Test void anotherHeadAndForgedApplicationCannotReadOrAct()throws Exception {
        UUID id=submitted();var other=account(RoleCode.DEPARTMENT_HEAD);var form=action(id,HeadDecision.FOR_APPROVAL,null);
        assertThat(as(other,()->heads.inbox())).isEmpty();
        for(String suffix:List.of("","/signature"))mvc.perform(get("/department-head/leave/"+id+suffix).with(user(principal(other)))).andExpect(status().isNotFound());
        as(other,()->{assertThatThrownBy(()->signing.prepare(id,form)).isInstanceOf(MasterDataNotFoundException.class);return null;});
        mvc.perform(get("/department-head/leave/"+UUID.randomUUID()).with(user(principal(head)))).andExpect(status().isNotFound());pendingWithoutAction(id);
    }
    @Test void draftCannotBeSeenOrSignedByHead() {
        UUID id=draft();as(head,()->{assertThatThrownBy(()->heads.get(id)).isInstanceOf(MasterDataNotFoundException.class);
            assertThatThrownBy(()->signing.prepare(id,action(id,HeadDecision.FOR_APPROVAL,null))).isInstanceOf(MasterDataNotFoundException.class);return null;});
    }
    @ParameterizedTest @ValueSource(strings={"enabled=false","account_locked=true","password_change_required=true","credentials_version=credentials_version+1"})
    void changedHeadAccountCannotAct(String change) {
        UUID id=submitted(),token=token(id,HeadDecision.RETURN_FOR_CORRECTION);jdbc.update("UPDATE user_accounts SET "+change+" WHERE id=?",head.getId());
        assertThatThrownBy(()->commit(id,token)).isInstanceOf(AccessDeniedException.class);pendingWithoutAction(id);
    }
    @Test void removedHeadRoleCannotActWithStaleSession() {
        UUID id=submitted(),token=token(id,HeadDecision.RETURN_FOR_CORRECTION);
        jdbc.update("DELETE FROM user_roles WHERE user_id=?",head.getId());
        assertThatThrownBy(()->commit(id,token)).isInstanceOf(AccessDeniedException.class);pendingWithoutAction(id);
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" ","wrong"})
    void passwordIsRequiredAndChecked(String password) {
        UUID id=submitted(),token=token(id,HeadDecision.RETURN_FOR_CORRECTION);
        as(head,()->{assertThatThrownBy(()->signing.commit(id,token,password,png(),"image/png")).isInstanceOf(FoundationValidationException.class);return null;});pendingWithoutAction(id);
        if("wrong".equals(password))assertThat(jdbc.queryForObject("SELECT failed_login_attempts FROM user_accounts WHERE id=?",Integer.class,head.getId())).isEqualTo(1);
    }
    @ParameterizedTest @ValueSource(strings={"missing","malformed","wrong-type"})
    void freshSignatureIsRequiredAndValidated(String kind) {
        UUID id=submitted(),token=token(id,HeadDecision.RETURN_FOR_CORRECTION);
        byte[] bytes=kind.equals("missing")?null:kind.equals("malformed")?new byte[]{1,2,3}:png();
        as(head,()->{assertThatThrownBy(()->signing.commit(id,token,PASSWORD,bytes,kind.equals("wrong-type")?"image/jpeg":"image/png")).isInstanceOf(FoundationValidationException.class);return null;});pendingWithoutAction(id);
    }
    @ParameterizedTest @EnumSource(value=HeadDecision.class,names={"FOR_DISAPPROVAL","RETURN_FOR_CORRECTION"})
    void negativeAndReturnRequireRemarks(HeadDecision decision) {
        UUID id=submitted();as(head,()->{assertThatThrownBy(()->signing.prepare(id,action(id,decision,"  "))).isInstanceOf(FoundationValidationException.class);return null;});pendingWithoutAction(id);
    }
    @Test void remarksHaveServerSideLengthLimit() {
        UUID id=submitted();as(head,()->{assertThatThrownBy(()->signing.prepare(id,action(id,HeadDecision.FOR_APPROVAL,"x".repeat(1001)))).isInstanceOf(jakarta.validation.ConstraintViolationException.class);return null;});
    }
    @ParameterizedTest @ValueSource(strings={"missing","expired","future","disabled","locked","password-change","role-removed","ambiguous"})
    void unavailableRoutingRollsBackAndPreservesLedger(String mode) {
        UUID id=submitted(),token=token(id,HeadDecision.FOR_APPROVAL);var before=ledger();
        if(!mode.equals("missing")) {
            var mayor=account(RoleCode.MAYOR);
            LocalDate from=mode.equals("future")?LocalDate.of(2027,1,1):START;
            LocalDate through=mode.equals("expired")?LocalDate.of(2026,8,31):null;
            authority(AuthorityType.MAYOR,mayor,employee.getDepartment().getId(),from,through);
            switch(mode) {
                case "disabled" -> jdbc.update("UPDATE user_accounts SET enabled=false WHERE id=?",mayor.getId());
                case "locked" -> jdbc.update("UPDATE user_accounts SET account_locked=true WHERE id=?",mayor.getId());
                case "password-change" -> jdbc.update("UPDATE user_accounts SET password_change_required=true WHERE id=?",mayor.getId());
                case "role-removed" -> jdbc.update("DELETE FROM user_roles WHERE user_id=?",mayor.getId());
                case "ambiguous" -> executive(AuthorityType.VICE_MAYOR);
                default -> { }
            }
        }
        assertThatThrownBy(()->commit(id,token)).isInstanceOf(FoundationValidationException.class);pendingWithoutAction(id);assertThat(ledger()).isEqualTo(before);
    }
    @Test void scopedExecutiveConfigurationOverridesGlobalAssignmentOfTheSameType() {
        authority(AuthorityType.MAYOR,account(RoleCode.MAYOR),null,START,null);
        UUID scoped=executive(AuthorityType.MAYOR),id=submitted();commit(id,token(id,HeadDecision.FOR_APPROVAL));
        assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND stage='APPROVING_AUTHORITY'",UUID.class,id)).isEqualTo(scoped);
    }
    @Test void soleGlobalExecutiveIsAnUnambiguousFallback() {
        UUID route=authority(AuthorityType.MAYOR,account(RoleCode.MAYOR),null,START,null),id=submitted();commit(id,token(id,HeadDecision.FOR_APPROVAL));
        assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND stage='APPROVING_AUTHORITY'",UUID.class,id)).isEqualTo(route);
    }
    @Test void scopedViceMayorDoesNotInventPriorityOverGlobalMayor() {
        authority(AuthorityType.MAYOR,account(RoleCode.MAYOR),null,START,null);
        UUID id=submitted();executive(AuthorityType.VICE_MAYOR);UUID token=token(id,HeadDecision.FOR_APPROVAL);
        assertThatThrownBy(()->commit(id,token)).isInstanceOf(FoundationValidationException.class);pendingWithoutAction(id);
    }
    @ParameterizedTest @ValueSource(strings={"DEPARTMENT_HEAD_RECOMMENDED","ROUTED_TO_APPROVING_AUTHORITY","DEPARTMENT_HEAD_SIGNED"})
    void anySuccessAuditFailureRollsBackActionAndRoute(String action) {
        executive(AuthorityType.MAYOR);UUID id=submitted(),token=token(id,HeadDecision.FOR_APPROVAL);var before=ledger();
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT head_audit_failure CHECK(action<>'"+action+"') NOT VALID");
        try { assertThatThrownBy(()->commit(id,token)).isInstanceOf(DataIntegrityViolationException.class); }
        finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT head_audit_failure"); }
        pendingWithoutAction(id);assertThat(ledger()).isEqualTo(before);commit(id,token);assertThat(count("leave_head_actions",id)).isEqualTo(1);
    }
    @Test void databaseRouteFailureRollsBackActionAndAudit() {
        executive(AuthorityType.MAYOR);UUID id=submitted(),token=token(id,HeadDecision.FOR_APPROVAL);var before=ledger();
        jdbc.execute("ALTER TABLE leave_application_routes ADD CONSTRAINT head_route_failure CHECK(stage<>'APPROVING_AUTHORITY') NOT VALID");
        try { assertThatThrownBy(()->commit(id,token)).isInstanceOf(DataIntegrityViolationException.class); }
        finally { jdbc.execute("ALTER TABLE leave_application_routes DROP CONSTRAINT head_route_failure"); }
        pendingWithoutAction(id);assertThat(ledger()).isEqualTo(before);
    }
    @Test void returnedCorrectionsResubmitWithNewSnapshotsSignaturesAndRoutes()throws Exception {
        completeIntakeRoute();
        UUID id=submitted();var before=ledger();var first=as(applicant,()->history.revision(id,0));var originalSignature=as(applicant,()->history.signature(id,0));
        UUID staleApplicantToken=jdbc.queryForObject("SELECT challenge_id FROM leave_applicant_signatures WHERE application_id=?",UUID.class,id);
        commit(id,token(id,HeadDecision.RETURN_FOR_CORRECTION));assertThat(statusOf(id)).isEqualTo(ApplicationStatus.RETURNED_FOR_CORRECTION);
        assertThat(as(applicant,()->history.events(id))).anyMatch(e->"Fictional recommendation reason".equals(e.get("remarks")));
        mvc.perform(get("/my/leave/"+id).with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(containsString("Fictional recommendation reason")));
        mvc.perform(get("/my/leave/"+id+"/edit").with(user(principal(applicant)))).andExpect(status().isOk());
        var f=form();f.setVersion(as(applicant,()->app.get(id).getVersion()));f.setLocation("Corrected fictional destination");f.setEndDate(DAY.plusDays(1));as(applicant,()->app.save(id,f));
        assertThat(as(head,()->heads.facts(id))).isEqualTo(first);
        assertThat(as(applicant,()->app.preview(id).workingDays())).isEqualByComparingTo("2.000");
        as(applicant,()->{assertThatThrownBy(()->applicantSigning.submit(id,staleApplicantToken,PASSWORD,png(),"image/png")).isInstanceOf(MasterDataConflictException.class);return null;});
        UUID fresh=as(applicant,()->applicantSigning.prepare(id,app.get(id).getVersion()));
        as(applicant,()->{assertThatThrownBy(()->applicantSigning.submit(id,fresh,PASSWORD,null,"image/png")).isInstanceOf(FoundationValidationException.class);return null;});
        as(applicant,()->applicantSigning.submit(id,fresh,PASSWORD,png(),"image/png"));
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_DEPARTMENT_HEAD);
        assertThat(as(applicant,()->history.revision(id,0))).isEqualTo(first);
        assertThat(as(applicant,()->history.signature(id,0))).isEqualTo(originalSignature);
        assertThat(as(applicant,()->history.revision(id,1)).get("location")).isEqualTo("Corrected fictional destination");
        assertThat(count("leave_applicant_signatures",id)).isEqualTo(2);assertThat(count("leave_application_routes",id)).isEqualTo(2);
        assertThat(count("leave_application_events",id)).isEqualTo(5);assertThat(count("leave_submission_revisions",id)).isEqualTo(2);
        assertThat(ledger()).isEqualTo(before);
        for(int revision=0;revision<2;revision++) {
            mvc.perform(get("/my/leave/"+id+"/revisions/"+revision).with(user(principal(applicant)))).andExpect(status().isOk());
            mvc.perform(get("/my/leave/"+id+"/revisions/"+revision+"/signature").with(user(principal(applicant)))).andExpect(status().isOk());
        }
        commit(id,token(id,HeadDecision.FOR_APPROVAL));assertThat(count("leave_head_actions",id)).isEqualTo(2);assertThat(ledger()).isEqualTo(before);
    }
    @Test void returnedApplicationCannotBeDeletedButCanSaveIncompleteCorrections() {
        UUID id=submitted();commit(id,token(id,HeadDecision.RETURN_FOR_CORRECTION));
        as(applicant,()->{assertThatThrownBy(()->app.delete(id,app.get(id).getVersion())).isInstanceOf(MasterDataConflictException.class);
            var f=new ApplicationForm();f.setVersion(app.get(id).getVersion());app.save(id,f);assertThat(app.preview(id).ready()).isFalse();return null;});
        assertThat(count("leave_submission_revisions",id)).isEqualTo(1);
    }
    @Test void routesAndEvidenceAreImmutableAfterConfigurationChanges() {
        UUID authority=executive(AuthorityType.MAYOR),id=submitted();commit(id,token(id,HeadDecision.FOR_APPROVAL));
        var route=jdbc.queryForList("SELECT * FROM leave_application_routes WHERE application_id=?",id);
        jdbc.update("UPDATE signing_authorities SET active=false WHERE id IN (?,?)",authority,headAssignment);
        assertThat(jdbc.queryForList("SELECT * FROM leave_application_routes WHERE application_id=?",id)).isEqualTo(route);
        for(String table:List.of("leave_head_actions","leave_head_challenges","leave_submission_revisions","leave_application_events","leave_application_routes","leave_applicant_signatures")) {
            assertThatThrownBy(()->jdbc.update("DELETE FROM "+table+" WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThatThrownBy(()->jdbc.update("UPDATE leave_head_actions SET remarks='tampered' WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE leave_submission_revisions SET facts='{}' WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET status='RETURNED_FOR_CORRECTION' WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @ParameterizedTest @EnumSource(value=HeadDecision.class,names={"FOR_APPROVAL","RETURN_FOR_CORRECTION"})
    void concurrentRecommendationAndCompetingActionCommitExactlyOnce(HeadDecision second)throws Exception {
        executive(AuthorityType.MAYOR);UUID id=submitted(),first=token(id,HeadDecision.FOR_APPROVAL),other=token(id,second);var before=ledger();
        var results=parallel(()->race(id,first),()->race(id,other));assertThat(results.stream().filter(Objects::nonNull).count()).isEqualTo(1);
        assertThat(count("leave_head_actions",id)).isEqualTo(1);assertThat(count("leave_applicant_signatures",id)).isEqualTo(1);
        assertThat(count("leave_application_routes",id)).isEqualTo(statusOf(id)==ApplicationStatus.PENDING_APPROVING_AUTHORITY?2:1);assertThat(ledger()).isEqualTo(before);
    }
    UUID race(UUID id,UUID token) { try { return commit(id,token); } catch(ConcurrencyFailureException|MasterDataConflictException e) { return null; } }
    @Test void staleVersionExpiredChallengeAndWrongTokenAreRejected() {
        UUID id=submitted();var form=action(id,HeadDecision.FOR_APPROVAL,null);form.setVersion(0L);
        as(head,()->{assertThatThrownBy(()->signing.prepare(id,form)).isInstanceOf(MasterDataConflictException.class);return null;});
        UUID valid=token(id,HeadDecision.RETURN_FOR_CORRECTION),expired=UUID.randomUUID();
        jdbc.update("INSERT INTO leave_head_challenges SELECT ?,application_id,revision,application_version,actor_id,credentials_version,action,remarks,created_at-interval '1 day',expires_at-interval '1 day' FROM leave_head_challenges WHERE id=?",expired,valid);
        assertThatThrownBy(()->commit(id,expired)).isInstanceOf(MasterDataConflictException.class);
        assertThatThrownBy(()->commit(id,UUID.randomUUID())).isInstanceOf(FoundationValidationException.class);pendingWithoutAction(id);
    }
    @Test void simultaneousAuthorityRetirementEitherPrecedesActionOrLeavesFrozenRoute()throws Exception {
        UUID assignment=executive(AuthorityType.MAYOR),id=submitted(),token=token(id,HeadDecision.FOR_APPROVAL);var before=ledger();
        var saved=as(admin,()->authorities.get(assignment));
        var form=new AuthorityForm();form.setVersion(saved.version());form.setAuthorityType(saved.authorityType());form.setUserId(saved.userId());
        form.setDepartmentId(saved.departmentId());form.setEffectiveFrom(saved.effectiveFrom());form.setActive(false);
        var results=parallel(()->{try{return commit(id,token);}catch(FoundationValidationException|ConcurrencyFailureException e){return null;}},
            ()->{try{return as(admin,()->authorities.save(assignment,form));}catch(ConcurrencyFailureException e){return null;}});
        if(results.getFirst()!=null) {
            assertThat(statusOf(id)).isEqualTo(ApplicationStatus.PENDING_APPROVING_AUTHORITY);
            assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND stage='APPROVING_AUTHORITY'",UUID.class,id)).isEqualTo(assignment);
        } else pendingWithoutAction(id);
        assertThat(ledger()).isEqualTo(before);
    }
    @Test void returnAuditFailureAndResubmissionAuditFailurePreservePriorEvidence() {
        UUID id=submitted(),token=token(id,HeadDecision.RETURN_FOR_CORRECTION);var before=ledger();
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT return_audit_failure CHECK(action<>'DEPARTMENT_HEAD_RETURNED') NOT VALID");
        try { assertThatThrownBy(()->commit(id,token)).isInstanceOf(DataIntegrityViolationException.class); }
        finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT return_audit_failure"); }
        pendingWithoutAction(id);commit(id,token);
        var snapshot=as(applicant,()->history.revision(id,0));
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT resubmit_audit_failure CHECK(action<>'EMPLOYEE_RESUBMITTED') NOT VALID");
        try { assertThatThrownBy(()->resubmit(id)).isInstanceOf(DataIntegrityViolationException.class); }
        finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT resubmit_audit_failure"); }
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.RETURNED_FOR_CORRECTION);
        assertThat(count("leave_applicant_signatures",id)).isEqualTo(1);assertThat(count("leave_application_routes",id)).isEqualTo(1);
        assertThat(count("leave_submission_revisions",id)).isEqualTo(1);assertThat(as(applicant,()->history.revision(id,0))).isEqualTo(snapshot);
        assertThat(ledger()).isEqualTo(before);
    }
    @Test void correctionResolvesNewDepartmentHeadAndRejectsPreviousHeadsChallenge() {
        UUID id=submitted(),oldToken=token(id,HeadDecision.FOR_APPROVAL);commit(id,token(id,HeadDecision.RETURN_FOR_CORRECTION));
        jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",headAssignment);
        var newHead=account(RoleCode.DEPARTMENT_HEAD);UUID newAssignment=authority(AuthorityType.DEPARTMENT_HEAD,newHead,employee.getDepartment().getId(),START,null);
        resubmit(id);
        assertThat(jdbc.queryForObject("SELECT authority_assignment_id FROM leave_application_routes WHERE application_id=? AND revision=1",UUID.class,id)).isEqualTo(newAssignment);
        assertThatThrownBy(()->commit(id,oldToken)).isInstanceOf(MasterDataNotFoundException.class);
        assertThat(as(newHead,()->heads.inbox())).anyMatch(r->r.get("id").equals(id));
        assertThat(count("leave_head_actions",id)).isEqualTo(1);
    }
    @Test void crossEmployeeCannotAccessPreservedRevisionOrCorrectReturnedApplication()throws Exception {
        UUID id=submitted();commit(id,token(id,HeadDecision.RETURN_FOR_CORRECTION));
        var other=account(RoleCode.EMPLOYEE);
        var e=employees.saveAndFlush(new gov.lgu.hrmis.employee.entity.Employee(unique(),employee.getDepartment(),employee.getPosition(),"Other","Fictional",null,null,null,null,null));
        jdbc.update("UPDATE user_accounts SET employee_id=? WHERE id=?",e.getId(),other.getId());
        for(String suffix:List.of("/revisions/0","/revisions/0/signature","/edit"))
            mvc.perform(get("/my/leave/"+id+suffix).with(user(principal(other)))).andExpect(status().isNotFound());
        mvc.perform(post("/my/leave/"+id+"/edit").with(user(principal(other))).with(csrf())).andExpect(status().isNotFound());
    }
    @Test void unsignedDatabaseTransitionAndOrphanActionCannotCommit() {
        UUID id=submitted();
        assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET status='RETURNED_FOR_CORRECTION',version=version+1 WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        UUID token=token(id,HeadDecision.RETURN_FOR_CORRECTION);
        var signature=as(applicant,()->history.signature(id));
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO leave_head_actions(application_id,revision,challenge_id,route_id,actor_id,action,remarks,signed_at,png,sha256,width,height)
            SELECT ?,0,?,r.id,?,'RETURN_FOR_CORRECTION','Fictional recommendation reason',c.created_at,?,?,600,200
            FROM leave_application_routes r JOIN leave_head_challenges c ON c.id=? WHERE r.application_id=?
            """,id,token,head.getId(),signature,SignatureImage.hash(signature),token,id)).isInstanceOf(DataIntegrityViolationException.class);
        pendingWithoutAction(id);
    }
    @Test void databaseUniqueConstraintsRejectDuplicateRoutesAndSignatures() {
        executive(AuthorityType.MAYOR);UUID id=submitted();commit(id,token(id,HeadDecision.FOR_APPROVAL));
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO leave_application_routes(application_id,revision,authority_assignment_id,approver_id,department_id,approver_name,authority_version,routed_at,stage,authority_type)
            SELECT application_id,revision,authority_assignment_id,approver_id,department_id,approver_name,authority_version,routed_at,stage,authority_type
            FROM leave_application_routes WHERE application_id=? AND stage='APPROVING_AUTHORITY'
            """,id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("""
            INSERT INTO leave_head_actions(application_id,revision,challenge_id,route_id,actor_id,action,remarks,signed_at,png,sha256,width,height)
            SELECT application_id,revision,challenge_id,route_id,actor_id,action,remarks,signed_at,png,sha256,width,height FROM leave_head_actions WHERE application_id=?
            """,id)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @Test void csrfMassAssignmentEscapingAndRepeatedHttpSubmit()throws Exception {
        executive(AuthorityType.MAYOR);UUID id=submitted();
        mvc.perform(post("/department-head/leave/"+id+"/sign").with(user(principal(head))).param("version","1").param("decision","FOR_APPROVAL")).andExpect(status().isForbidden());
        var response=mvc.perform(post("/department-head/leave/"+id+"/sign").with(user(principal(head))).with(csrf()).param("version","1").param("decision","RETURN_FOR_CORRECTION")
            .param("remarks","<script>fictional</script>").param("approverId",applicant.getId().toString()).param("status","PENDING_APPROVING_AUTHORITY"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("&lt;script&gt;fictional&lt;/script&gt;"))).andReturn();
        UUID token=(UUID)response.getModelAndView().getModel().get("challenge");
        mvc.perform(multipart("/department-head/leave/"+id+"/commit").file(new MockMultipartFile("signature","signature.png","image/png",png()))
            .param("challenge",token.toString()).param("currentPassword",PASSWORD).with(user(principal(head)))).andExpect(status().isForbidden());
        for(int attempt=0;attempt<2;attempt++) {
            var request=multipart("/department-head/leave/"+id+"/commit").file(new MockMultipartFile("signature","signature.png","image/png",png()))
                .param("challenge",token.toString()).param("currentPassword",PASSWORD).param("decision","FOR_APPROVAL").with(user(principal(head))).with(csrf());
            mvc.perform(request).andExpect(attempt==0?status().is3xxRedirection():status().isConflict());
        }
        assertThat(statusOf(id)).isEqualTo(ApplicationStatus.RETURNED_FOR_CORRECTION);
        assertThat(count("leave_head_actions",id)).isEqualTo(1);
        mvc.perform(get("/my/leave/"+id).with(user(principal(applicant)))).andExpect(status().isOk()).andExpect(content().string(containsString("&lt;script&gt;fictional&lt;/script&gt;")));
        assertThat(jdbc.queryForList("SELECT after_data::text FROM audit_logs WHERE entity_id=?",String.class,id).toString()).doesNotContain("<script>");
    }
}
