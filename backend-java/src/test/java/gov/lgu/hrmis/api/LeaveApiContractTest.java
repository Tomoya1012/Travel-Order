package gov.lgu.hrmis.api;

import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999;
import gov.lgu.hrmis.security.AccountAuthenticationService;
import gov.lgu.hrmis.security.AccountPrincipal;
import gov.lgu.hrmis.security.DatabaseAuthenticationProvider;
import gov.lgu.hrmis.security.SecurityConfiguration;
import gov.lgu.hrmis.security.SessionAccountService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({AuthApiController.class, LeaveCalculatorApiController.class})
@Import({
    SecurityConfiguration.class,
    DatabaseAuthenticationProvider.class,
    ApiExceptionHandler.class,
    CscPolicy1999.class
})
class LeaveApiContractTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private AuthenticationManager authenticationManager;
    @MockitoBean private AccountAuthenticationService accounts;
    @MockitoBean private SessionAccountService sessionAccounts;
    @MockitoBean private UserAccountRepository userAccounts;
    @MockitoBean private UserRoleRepository userRoles;

    @BeforeEach
    void allowActiveSessions() {
        when(sessionAccounts.isCurrent(any(AccountPrincipal.class))).thenReturn(true);
    }

    @Test
    void unauthenticatedApiRequestsReturn401NotHtmlRedirect() throws Exception {
        mvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/v1/leave/calculator")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void csrfEndpointIssuesTokenCookieAndLoginRequiresCsrf() throws Exception {
        mvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"password\":\"wrong\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"\",\"password\":\"\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void calculatorUsesExactCscDecimalsAndExcludesMonetization() throws Exception {
        String body = """
                {
                  "employment_status": "PERMANENT",
                  "start_date": "2026-01-01",
                  "as_of_date": "2026-01-31",
                  "opening_vl": "0.000",
                  "opening_sl": "0.000",
                  "used_vl": "0.000",
                  "used_sl": "0.000",
                  "lwop_days": "1.50",
                  "tardiness_hours": 0,
                  "tardiness_minutes": 0,
                  "undertime_hours": 0,
                  "undertime_minutes": 0,
                  "forecast_months": 3,
                  "planned_vl": "0.000",
                  "planned_sl": "0.000"
                }
                """;

        mvc.perform(post("/api/v1/leave/calculator")
                .with(user(principal("HR")))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.covered").value(true))
                .andExpect(jsonPath("$.earned_vl").value("1.188"))
                .andExpect(jsonPath("$.lwop_adjustment").value("-0.062"))
                .andExpect(jsonPath("$.vl_balance").value("1.188"))
                .andExpect(jsonPath("$.forecast.months").value(3))
                .andExpect(jsonPath("$.forecast.earned_vl").value("3.750"))
                .andExpect(content().string(not(containsString("monetiz"))));
    }

    @Test
    void calculatorBlocksJobOrderAndCosAccrualAndRejectsInvalidDates() throws Exception {
        String joBody = """
                {
                  "employment_status": "JOB_ORDER",
                  "start_date": "2026-01-01",
                  "as_of_date": "2026-03-31",
                  "opening_vl": "0.000",
                  "opening_sl": "0.000",
                  "used_vl": "0.000",
                  "used_sl": "0.000",
                  "lwop_days": "0.000",
                  "tardiness_hours": 0,
                  "tardiness_minutes": 0,
                  "undertime_hours": 0,
                  "undertime_minutes": 0,
                  "forecast_months": 3,
                  "planned_vl": "0.000",
                  "planned_sl": "0.000"
                }
                """;

        mvc.perform(post("/api/v1/leave/calculator")
                .with(user(principal("EMPLOYEE")))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(joBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.covered").value(false))
                .andExpect(jsonPath("$.earned_vl").value("0.000"))
                .andExpect(jsonPath("$.earned_sl").value("0.000"))
                .andExpect(jsonPath("$.forecast.earned_vl").value("0.000"));

        String invalidBody = joBody.replace("2026-03-31", "2025-12-31");
        mvc.perform(post("/api/v1/leave/calculator")
                .with(user(principal("EMPLOYEE")))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(invalidBody))
                .andExpect(status().isUnprocessableEntity());
    }

    private static AccountPrincipal principal(String role) {
        return new AccountPrincipal(
                UUID.randomUUID(), role.toLowerCase(),
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
