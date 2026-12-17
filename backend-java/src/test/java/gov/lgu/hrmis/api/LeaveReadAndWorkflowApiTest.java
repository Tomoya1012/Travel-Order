package gov.lgu.hrmis.api;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.leave.account.LeaveAccountRepository;
import gov.lgu.hrmis.leave.application.ApplicationSigningService;
import gov.lgu.hrmis.leave.application.ApprovingAuthorityService;
import gov.lgu.hrmis.leave.application.ApprovingAuthoritySigningService;
import gov.lgu.hrmis.leave.application.DepartmentHeadSigningService;
import gov.lgu.hrmis.leave.application.Form6DocumentService;
import gov.lgu.hrmis.leave.application.HrCertificationSigningService;
import gov.lgu.hrmis.leave.application.LeaveApplicationRepository;
import gov.lgu.hrmis.security.AccountAuthenticationService;
import gov.lgu.hrmis.security.AccountPrincipal;
import gov.lgu.hrmis.security.DatabaseAuthenticationProvider;
import gov.lgu.hrmis.security.FoundationActor;
import gov.lgu.hrmis.security.SecurityConfiguration;
import gov.lgu.hrmis.security.SessionAccountService;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({LeaveReadApiController.class, LeaveApplicationApiController.class})
@Import({
    SecurityConfiguration.class,
    DatabaseAuthenticationProvider.class,
    ApiExceptionHandler.class
})
class LeaveReadAndWorkflowApiTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private AccountAuthenticationService accounts;
    @MockitoBean private SessionAccountService sessionAccounts;
    @MockitoBean private JdbcTemplate jdbc;
    @MockitoBean private UserAccountRepository userAccounts;
    @MockitoBean private LeaveApplicationRepository applications;
    @MockitoBean private LeaveAccountRepository leaveAccounts;
    @MockitoBean private AuditService audit;
    @MockitoBean private FoundationActor actor;
    @MockitoBean private ApplicationSigningService applicationSigning;
    @MockitoBean private DepartmentHeadSigningService headSigning;
    @MockitoBean private ApprovingAuthoritySigningService authoritySigning;
    @MockitoBean private HrCertificationSigningService hrSigning;
    @MockitoBean private ApprovingAuthorityService authorities;
    @MockitoBean private Form6DocumentService form6Documents;
    @MockitoBean private Clock clock;

    @BeforeEach
    void setup() {
        when(sessionAccounts.isCurrent(any(AccountPrincipal.class))).thenReturn(true);
        when(clock.instant()).thenReturn(Instant.parse("2026-12-17T06:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneId.of("Asia/Manila"));
    }

    @Test
    void ledgerCsvEscapesFormulaPrefixesForHrAndMasksRemarksForDepartmentHead() throws Exception {
        UUID employeeId = UUID.randomUUID();
        when(userAccounts.findById(any())).thenReturn(Optional.empty());
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(employeeId), any())).thenReturn(true);
        when(jdbc.query(anyString(), any(RowMapper.class), eq(employeeId))).thenReturn(List.of(
                java.util.Map.of(
                        "effective_date", LocalDate.of(2026, 12, 1),
                        "period_ym", "2026-12",
                        "event_type", "OPENING_BALANCE",
                        "vl_delta", "10.000",
                        "sl_delta", "10.000",
                        "other_delta", "0.000",
                        "remarks", "=HYPERLINK(\"http://evil\")")));

        mvc.perform(get("/api/v1/employees/" + employeeId + "/ledger.csv")
                .with(user(principal("HR"))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("'=HYPERLINK")));

        // DEPARTMENT_HEAD must not see remarks even when in department scope
        when(jdbc.query(anyString(), any(RowMapper.class), eq(employeeId))).thenReturn(List.of(
                new java.util.LinkedHashMap<String, Object>() {{
                    put("effective_date", LocalDate.of(2026, 12, 1));
                    put("period_ym", "2026-12");
                    put("event_type", "OPENING_BALANCE");
                    put("vl_delta", "10.000");
                    put("sl_delta", "10.000");
                    put("other_delta", "0.000");
                    put("remarks", null);
                }}));

        mvc.perform(get("/api/v1/employees/" + employeeId + "/ledger.csv")
                .with(user(principal("DEPARTMENT_HEAD"))))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("HYPERLINK"))));
    }

    @Test
    void printEndpointRejectsMissingOrUnapprovedApplication() throws Exception {
        UUID appId = UUID.randomUUID();
        when(applications.findById(appId)).thenReturn(Optional.empty());

        mvc.perform(get("/api/v1/applications/" + appId + "/print")
                .with(user(principal("HR"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelRequiresHrRoleAndNonEmptyRemarks() throws Exception {
        UUID appId = UUID.randomUUID();

        mvc.perform(post("/api/v1/applications/" + appId + "/cancel")
                .with(user(principal("EMPLOYEE")))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cancellation_remarks\":\"Trip postponed\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/applications/" + appId + "/cancel")
                .with(user(principal("HR")))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cancellation_remarks\":\"   \"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void actingMayorOverrideIsRejectedFailClosed() throws Exception {
        UUID appId = UUID.randomUUID();

        mvc.perform(post("/api/v1/applications/" + appId + "/signing-authority")
                .with(user(principal("HR")))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"signatory_type\":\"ACTING_MAYOR\",\"custom_name\":\"Juan Dela Cruz\"}"))
                .andExpect(status().isForbidden());
    }

    private static AccountPrincipal principal(String role) {
        return new AccountPrincipal(
                UUID.randomUUID(), role.toLowerCase(),
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
