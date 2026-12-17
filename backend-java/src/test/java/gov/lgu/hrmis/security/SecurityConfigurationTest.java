package gov.lgu.hrmis.security;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SecurityConfigurationTest.ProbeController.class)
@Import({SecurityConfiguration.class, DatabaseAuthenticationProvider.class,
        SecurityConfigurationTest.ProbeController.class})
class SecurityConfigurationTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private AccountAuthenticationService accounts;
    @MockitoBean private SessionAccountService sessionAccounts;

    @BeforeEach
    void allowCurrentAccountSessions() {
        when(sessionAccounts.isCurrent(any(AccountPrincipal.class))).thenReturn(true);
    }

    @Test
    void publicPagesHaveSecurityHeadersAndPrivatePagesRequireLogin() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().exists("Content-Security-Policy"));
        mvc.perform(get("/login")).andExpect(status().isOk());
        mvc.perform(get("/"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("http://localhost/login"));
        mvc.perform(get("/admin/departments"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("http://localhost/login"));
    }

    @Test
    void administratorRoleOpensOnlyImplementedMaintenanceRoutes() throws Exception {
        for (String route : List.of("/admin/departments", "/admin/positions")) {
            mvc.perform(get(route).with(user(principal("SYSTEM_ADMIN"))))
                    .andExpect(status().isOk());
            for (String role : List.of("EMPLOYEE", "HR", "DEPARTMENT_HEAD", "MAYOR", "VICE_MAYOR")) {
                mvc.perform(get(route).with(user(principal(role))))
                        .andExpect(status().isForbidden());
            }
        }
        for (String role : List.of("HR", "SYSTEM_ADMIN")) {
            mvc.perform(get("/employees").with(user(principal(role)))).andExpect(status().isOk());
        }
        for (String route : List.of("/leave/applications", "/actuator/env", "/admin/users", "/admin/positions-extra")) {
            mvc.perform(get(route).with(user(principal("SYSTEM_ADMIN"))))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/actuator/health").with(user(principal("SYSTEM_ADMIN"))).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void maintenanceWritesRequireBothAdministratorRoleAndCsrf() throws Exception {
        mvc.perform(post("/admin/departments").with(user(principal("SYSTEM_ADMIN"))))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/departments").with(user(principal("HR"))).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/departments").with(user(principal("SYSTEM_ADMIN"))).with(csrf()))
                .andExpect(status().isOk());
    }

    @Test
    void loginRequiresCsrfAndHasNoDefaultAccount() throws Exception {
        mvc.perform(post("/login").param("username", "user").param("password", "unused"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(accounts);
        when(accounts.authenticate("user", "unused")).thenReturn(Optional.empty());
        mvc.perform(post("/login").with(csrf()).param("username", "user").param("password", "unused"))
                .andExpect(redirectedUrl("/login?error")).andExpect(unauthenticated());
    }

    @Test
    void successfulLoginChangesSessionIdAndPostLogoutInvalidatesSession() throws Exception {
        var principal = new AccountPrincipal(UUID.randomUUID(), "fictional-admin",
                List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN")));
        when(accounts.authenticate("fictional-admin", "correct")).thenReturn(Optional.of(principal));
        MockHttpSession session = new MockHttpSession();
        String originalSessionId = session.getId();
        mvc.perform(post("/login").session(session).with(csrf())
                        .param("username", "fictional-admin").param("password", "correct"))
                .andExpect(redirectedUrl("/")).andExpect(authenticated().withUsername("fictional-admin"));
        assertThat(session.getId()).isNotEqualTo(originalSessionId);
        mvc.perform(get("/admin/departments").session(session)).andExpect(status().isOk());
        mvc.perform(get("/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(redirectedUrl("/login?logout")).andExpect(unauthenticated());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void changedAccountOrRolesInvalidatesExistingSessionBeforeAuthorization() throws Exception {
        when(sessionAccounts.isCurrent(any(AccountPrincipal.class))).thenReturn(false);
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/admin/departments").session(session).with(user(principal("SYSTEM_ADMIN"))))
                .andExpect(redirectedUrl("http://localhost/login")).andExpect(unauthenticated());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void unexpectedAuthenticatedIdentityIsRejected() throws Exception {
        mvc.perform(get("/admin/departments").with(user("unexpected").roles("SYSTEM_ADMIN")))
                .andExpect(redirectedUrl("http://localhost/login")).andExpect(unauthenticated());
    }

    private static AccountPrincipal principal(String role) {
        return new AccountPrincipal(UUID.randomUUID(), "fictional-user",
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @RestController
    static class ProbeController {

        @GetMapping({"/", "/login", "/actuator/health", "/admin/departments", "/admin/positions", "/employees"})
        String page() {
            return "page";
        }

        @PostMapping("/admin/departments")
        String createDepartment() {
            return "saved";
        }
    }
}
