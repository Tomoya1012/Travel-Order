package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.account.OpeningBalanceForm;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.identity.entity.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@AutoConfigureMockMvc
class LaunchScopeIT extends SignedWorkflowIntegrationSupport {
    @Autowired MockMvc mvc; @Autowired PendingLeaveIssuesService issues;
    @Autowired gov.lgu.hrmis.work.calendar.OfficialCalendarService calendar;
    List<UUID> holidays=new ArrayList<>();
    @AfterEach void retireCalendar(){for(var id:holidays)jdbc.update("UPDATE official_calendar_days SET active=false WHERE id=?",id);}
    ApplicationForm form(String code){var f=new ApplicationForm();f.setLeaveTypeId(types.findByCode(code).orElseThrow().getId());f.setStartDate(DAY);f.setEndDate(DAY);f.setCommutation(Commutation.NOT_REQUESTED);f.setDetailKind(code.equals("SL")?DetailKind.OUT_PATIENT:DetailKind.WITHIN_PHILIPPINES);if(code.equals("SL"))f.setIllness("Fictional illness");else f.setLocation("Fictional location");return f;}
    @ParameterizedTest @ValueSource(strings={"abroad","commutation"})
    void supportedOptionsStillRequireApplicantSignature(String mode)throws Exception{
        var f=form("VL");if(mode.equals("abroad"))f.setDetailKind(DetailKind.ABROAD);else f.setCommutation(Commutation.REQUESTED);
        UUID id=as(applicant,()->applications.save(null,f));
        assertThat(as(applicant,()->applications.preview(id).ready())).isTrue();
        UUID token=as(applicant,()->applicantSigning.prepare(id,0));
        assertThatThrownBy(()->as(applicant,()->applicantSigning.submit(id,token,PASSWORD,null,"image/png"))).isInstanceOf(FoundationValidationException.class);
        mvc.perform(get("/my/leave/{id}",id).with(user(principal(applicant)))).andExpect(status().isOk());
        mvc.perform(post("/my/leave/{id}/sign",id).with(user(principal(applicant))).with(csrf()).param("version","0")).andExpect(status().isOk());
        assertThat(state(id)).isEqualTo("DRAFT");assertThat(count("leave_applicant_signatures",id)).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"unpaid","particulars"})
    void unsupportedApprovalIsBlockedBeforeChallengeAndForgedPost(String mode)throws Exception{
        UUID id=routed();var f=new AuthorityDecisionForm();f.setVersion(as(applicant,()->applications.get(id).getVersion()));f.setDecision(AuthorityDecision.APPROVE);f.setDaysWithPay(mode.equals("unpaid")?new BigDecimal("0.5"):BigDecimal.ONE);f.setDaysWithoutPay(mode.equals("unpaid")?new BigDecimal("0.5"):BigDecimal.ZERO);if(mode.equals("particulars"))f.setOtherParticulars("Fictional unsupported particulars");
        assertThatThrownBy(()->as(mayor,()->authoritySigning.prepare(id,f))).isInstanceOf(FoundationValidationException.class);
        mvc.perform(post("/approving-authority/leave/{id}/sign",id).with(user(principal(mayor))).with(csrf()).param("version",f.getVersion().toString()).param("decision","APPROVE").param("daysWithPay",f.getDaysWithPay().toString()).param("daysWithoutPay",f.getDaysWithoutPay().toString()).param("otherParticulars",mode.equals("particulars")?"Fictional unsupported particulars":""))
            .andExpect(status().isBadRequest());
        assertThat(state(id)).isEqualTo("PENDING_APPROVING_AUTHORITY");assertThat(count("leave_authority_decisions",id)).isZero();assertThat(count("leave_authority_challenges",id)).isZero();
    }
    @Test void preexistingUnsupportedApprovalChallengeCannotBeCommitted(){
        UUID id=routed(),token=UUID.randomUUID();
        jdbc.update("INSERT INTO leave_authority_challenges(id,application_id,revision,application_version,actor_id,credentials_version,action,days_with_pay,days_without_pay,created_at,expires_at) SELECT ?,id,revision,version,?,0,'APPROVE',0.5,0.5,?,? FROM leave_applications WHERE id=?",token,mayor.getId(),java.sql.Timestamp.from(clock.instant()),java.sql.Timestamp.from(clock.instant().plusSeconds(600)),id);
        assertThatThrownBy(()->as(mayor,()->authoritySigning.commit(id,token,PASSWORD,png(),"image/png"))).isInstanceOf(gov.lgu.hrmis.organization.MasterDataConflictException.class).hasMessageContaining("fresh decision");
        assertThat(count("leave_authority_decisions",id)).isZero();assertThat(state(id)).isEqualTo("PENDING_APPROVING_AUTHORITY");
    }
    @ParameterizedTest @ValueSource(strings={"VL","SL"})
    void ordinarySupportedLeaveCompletes(String code){
        if(code.equals("SL")){var opening=new OpeningBalanceForm();opening.setEmployeeId(employee.getId());opening.setLeaveTypeId(types.findByCode("SL").orElseThrow().getId());opening.setAmount(new BigDecimal("15"));opening.setEffectiveDate(DAY.minusDays(6));opening.setVerified(true);opening.setSource("FICTIONAL");opening.setReference(unique());as(hr,()->credits.initialize(opening));}
        UUID id=as(applicant,()->applications.save(null,form(code)));resubmit(id);recommend(id,HeadDecision.FOR_APPROVAL);decide(id,AuthorityDecision.APPROVE);finish(id);
        assertThat(state(id)).isEqualTo("FINALIZED");assertThat(count("leave_hr_certifications",id)).isEqualTo(1);
    }
    @ParameterizedTest @ValueSource(strings={"abroad","commutation"})
    void signedHeaderCannotBeAlteredToNewlySupportedOptions(String mode){
        UUID id=approved();var before=rows("leave_applications");
        assertThatThrownBy(()->jdbc.update("UPDATE leave_applications SET "+(mode.equals("abroad")?"detail_kind='ABROAD'":"commutation='REQUESTED'")+" WHERE id=?",id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(rows("leave_applications")).isEqualTo(before);assertThat(count("leave_hr_certifications",id)).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"head-account","mayor-role","mayor-assignment","hr-assignment"})
    void unavailableRoutedOfficerIsReportedWithoutReassignment(String mode)throws Exception{
        UUID id=mode.equals("head-account")?submitted():mode.equals("hr-assignment")?approved():routed();
        var before=rows("leave_application_routes");
        switch(mode){case "head-account"->jdbc.update("UPDATE user_accounts SET account_locked=true WHERE id=?",head.getId());case "mayor-role"->jdbc.update("DELETE FROM user_roles WHERE user_id=?",mayor.getId());default->jdbc.update("UPDATE signing_authorities SET active=false WHERE user_id=?",mode.equals("hr-assignment")?certifier.getId():mayor.getId());}
        assertThat(as(admin,()->issues.list()).stream().filter(i->i.id().equals(id)).findFirst().orElseThrow().reasons()).anyMatch(s->s.contains("Routed"));
        mvc.perform(get("/leave-operations/issues").with(user(principal(hr)))).andExpect(status().isOk()).andExpect(content().string(containsString("Routed")));
        assertThat(rows("leave_application_routes")).isEqualTo(before);
    }
    @Test void departmentHeadAssignmentRemainsFrozen(){
        UUID id=submitted();jdbc.update("UPDATE signing_authorities SET active=false WHERE user_id=?",head.getId());
        assertThat(as(admin,()->issues.list()).stream().filter(i->i.id().equals(id)).findFirst().orElseThrow().reasons()).noneMatch(s->s.contains("authority assignment"));
        recommend(id,HeadDecision.FOR_APPROVAL);assertThat(state(id)).isEqualTo("PENDING_APPROVING_AUTHORITY");
    }
    @ParameterizedTest @ValueSource(strings={"calendar","schedule"})
    void changedCalculationIsReportedAndCannotFinalize(String mode){
        UUID id=approved();var before=rows("leave_submission_revisions");
        if(mode.equals("calendar")){var f=new gov.lgu.hrmis.work.calendar.CalendarDayForm();f.setDate(DAY);f.setName("Fictional holiday");f.setType(gov.lgu.hrmis.work.calendar.CalendarDayType.REGULAR_HOLIDAY);f.setSourceReference(unique());f.setAnnouncedOn(DAY.minusDays(10));holidays.add(as(admin,()->calendar.save(null,f)));}
        else{jdbc.update("UPDATE employee_schedule_assignments SET active=false WHERE employee_id=?",employee.getId());assign(compressed(),START,null);}
        assertThat(as(hr,()->issues.list()).stream().filter(i->i.id().equals(id)).findFirst().orElseThrow().reasons()).anyMatch(s->s.contains("facts changed"));
        assertThatThrownBy(()->finish(id)).isInstanceOf(FoundationValidationException.class);assertThat(count("leave_hr_certifications",id)).isZero();assertThat(rows("leave_submission_revisions")).isEqualTo(before);
    }
    @Test void invalidLeaveConfigurationIsReportedWithoutTransactionFailure()throws Exception{
        UUID id=approved();var before=rows("leave_application_events");
        jdbc.update("UPDATE leave_types SET active=false WHERE code='VL'");
        try {
            assertThat(as(hr,()->issues.list()).stream().filter(i->i.id().equals(id)).findFirst().orElseThrow().reasons())
                .anyMatch(s->s.contains("cannot be used"));
            mvc.perform(get("/leave-operations/issues").with(user(principal(hr)))).andExpect(status().isOk());
            assertThat(rows("leave_application_events")).isEqualTo(before);
        } finally {jdbc.update("UPDATE leave_types SET active=true WHERE code='VL'");}
    }
    @Test void issuesAreRestrictedAndReadOnly()throws Exception{
        approved();var before=rows("leave_application_events");
        mvc.perform(get("/leave-operations/issues").with(user(principal(applicant)))).andExpect(status().isForbidden());
        assertThatThrownBy(()->as(applicant,()->issues.list())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        mvc.perform(post("/leave-operations/issues").with(user(principal(admin))).with(csrf())).andExpect(status().isForbidden());
        as(hr,()->issues.list());assertThat(rows("leave_application_events")).isEqualTo(before);
    }
}
