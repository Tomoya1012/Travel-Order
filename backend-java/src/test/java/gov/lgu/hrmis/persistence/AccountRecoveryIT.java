package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.employee.entity.Employee;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.identity.dto.AccountCreateForm;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.identity.service.AccountManagementService;
import gov.lgu.hrmis.organization.department.*;
import gov.lgu.hrmis.organization.position.*;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccountRecoveryIT extends PostgresIntegrationTestSupport {
    private static final String ORIGINAL = "Fictional original password 2026!";
    private static final String TEMPORARY = "Fictional temporary password 2026!";
    private static final String NEW_PASSWORD = "Fictional chosen private password 2026!";
    @Autowired MockMvc mvc;
    @Autowired UserAccountRepository accounts;
    @Autowired UserRoleRepository assignments;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired EmployeeRepository employees;
    @Autowired DepartmentRepository departments;
    @Autowired PositionRepository positions;
    @Autowired AccountManagementService management;
    private UserAccount administrator;
    private UserAccount hr;

    @BeforeAll
    void fixtures() { administrator = account(RoleCode.SYSTEM_ADMIN); hr = account(RoleCode.HR); }

    static Stream<Arguments> recoveryRoles() {
        return Stream.of(RoleCode.HR, RoleCode.SYSTEM_ADMIN)
                .flatMap(actor -> Arrays.stream(RoleCode.values()).map(target -> Arguments.of(actor, target)));
    }

    @ParameterizedTest
    @MethodSource("recoveryRoles")
    void bothSupportRolesResetEveryRoleWithoutSeeingExistingPasswords(RoleCode actorRole, RoleCode targetRole) throws Exception {
        UserAccount operator = actorRole == RoleCode.HR ? hr : administrator;
        UserAccount target = account(targetRole);
        MockHttpSession targetSession = login(target, ORIGINAL);
        MockHttpSession session = login(operator, ORIGINAL);
        String oldHash = target.getPasswordHash();
        for (String path : new String[]{"/accounts", "/accounts/" + target.getId() + "/reset"}) {
            mvc.perform(get(path).session(session)).andExpect(status().isOk())
                    .andExpect(content().string(not(containsString(oldHash))))
                    .andExpect(content().string(not(containsString(ORIGINAL))))
                    .andExpect(content().string(not(containsString("passwordHash"))));
        }
        mvc.perform(resetRequest(target, TEMPORARY, ORIGINAL).session(session).with(csrf()))
                .andExpect(redirectedUrl("/accounts"));
        UserAccount saved = accounts.findById(target.getId()).orElseThrow();
        assertThat(encoder.matches(TEMPORARY, saved.getPasswordHash())).isTrue();
        assertThat(encoder.matches(ORIGINAL, saved.getPasswordHash())).isFalse();
        assertThat(saved.getCredentialsVersion()).isEqualTo(1);
        assertThat(saved.isPasswordChangeRequired()).isTrue();
        mvc.perform(get("/").session(targetSession)).andExpect(redirectedUrlPattern("**/login"));
        assertThat(targetSession.isInvalid()).isTrue();
        failedLogin(target, ORIGINAL);
        MockHttpSession temporarySession = login(target, TEMPORARY);
        mvc.perform(get("/").session(temporarySession)).andExpect(redirectedUrl("/account/password"));
        var event = jdbc.queryForMap("SELECT actor_user_id, after_data::text AS details FROM audit_logs WHERE entity_id = ? AND action = 'PASSWORD_RESET'", target.getId());
        assertThat(event).containsEntry("actor_user_id", operator.getId());
        assertThat(event.get("details").toString()).doesNotContain(ORIGINAL, TEMPORARY, oldHash);
    }

    @Test
    void administratorProvisionsRolesAndLinkedEmployeeWithoutSigningAuthority() throws Exception {
        MockHttpSession session = login(administrator, ORIGINAL);
        Department department = departments.saveAndFlush(new Department(unique(), "Fictional Department"));
        Position position = positions.saveAndFlush(new Position("Fictional Position"));
        Employee employee = employees.saveAndFlush(new Employee(unique(), department, position, "Person", "Fictional", null, null, null, null, null));
        String username = unique();
        mvc.perform(get("/accounts/new").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString(employee.getEmployeeNo())));
        mvc.perform(createRequest(username, TEMPORARY, ORIGINAL).session(session).with(csrf())
                        .param("employeeId", employee.getId().toString()).param("roles", "EMPLOYEE", "DEPARTMENT_HEAD"))
                .andExpect(redirectedUrl("/accounts"));
        UserAccount created = accounts.findByUsername(username).orElseThrow();
        assertThat(created.isEnabled()).isTrue();
        assertThat(created.isPasswordChangeRequired()).isTrue();
        assertThat(created.getPasswordHash()).startsWith("{bcrypt}").doesNotContain(TEMPORARY);
        assertThat(accounts.findByEmployee_Id(employee.getId()).orElseThrow().getId()).isEqualTo(created.getId());
        assertThat(jdbc.queryForList("SELECT r.code FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=?", String.class, created.getId()))
                .containsExactlyInAnyOrder("EMPLOYEE", "DEPARTMENT_HEAD");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM signing_authorities WHERE user_id=?", Long.class, created.getId())).isZero();
        mvc.perform(createRequest(username, TEMPORARY, ORIGINAL).session(session).with(csrf()).param("roles", "EMPLOYEE"))
                .andExpect(status().isConflict()).andExpect(content().string(not(containsString(TEMPORARY))))
                .andExpect(content().string(not(containsString(ORIGINAL))));
        mvc.perform(createRequest(unique(), TEMPORARY, ORIGINAL).session(session).with(csrf())
                        .param("employeeId", employee.getId().toString()).param("roles", "EMPLOYEE"))
                .andExpect(status().isConflict());
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"HR", "SYSTEM_ADMIN"}, mode = EnumSource.Mode.EXCLUDE)
    void otherRolesCannotAccessAccountsOrResetPasswords(RoleCode role) throws Exception {
        MockHttpSession session = login(account(role), ORIGINAL);
        mvc.perform(get("/accounts").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/accounts/" + administrator.getId() + "/reset").session(session)).andExpect(status().isForbidden());
        mvc.perform(resetRequest(administrator, TEMPORARY, ORIGINAL).session(session).with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    void hrCannotProvisionAccountsAndCsrfIsRequired() throws Exception {
        MockHttpSession session = login(hr, ORIGINAL);
        mvc.perform(get("/accounts/new").session(session)).andExpect(status().isForbidden());
        mvc.perform(createRequest(unique(), TEMPORARY, ORIGINAL).session(session).with(csrf()).param("roles", "EMPLOYEE"))
                .andExpect(status().isForbidden());
        withSession(session, () -> assertThatThrownBy(() -> management.create(new AccountCreateForm())).isInstanceOf(AccessDeniedException.class));
        mvc.perform(resetRequest(administrator, TEMPORARY, ORIGINAL).session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/accounts")).andExpect(status().is3xxRedirection());
    }

    @Test
    void temporaryPasswordMustBeChangedBeforeAnyBusinessActionsAndAllSessionsEndOnChange() throws Exception {
        UserAccount target = account(RoleCode.SYSTEM_ADMIN);
        MockHttpSession support = login(hr, ORIGINAL);
        mvc.perform(resetRequest(target, TEMPORARY, ORIGINAL).session(support).with(csrf())).andExpect(redirectedUrl("/accounts"));
        MockHttpSession first = login(target, TEMPORARY);
        MockHttpSession second = login(target, TEMPORARY);
        for (String path : new String[]{"/employees", "/accounts", "/accounts/new", "/admin/departments"}) {
            mvc.perform(get(path).session(first)).andExpect(redirectedUrl("/account/password"));
        }
        mvc.perform(createRequest(unique(), NEW_PASSWORD, TEMPORARY).session(first).with(csrf()).param("roles", "SYSTEM_ADMIN"))
                .andExpect(redirectedUrl("/account/password"));
        mvc.perform(get("/account/password").session(first)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Change your temporary password")));
        mvc.perform(changeRequest(TEMPORARY, TEMPORARY).session(first).with(csrf())).andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString(TEMPORARY))));
        mvc.perform(changeRequest(TEMPORARY, NEW_PASSWORD).session(first).with(csrf()))
                .andExpect(redirectedUrl("/login?passwordChanged"));
        assertThat(first.isInvalid()).isTrue();
        mvc.perform(get("/").session(second)).andExpect(redirectedUrlPattern("**/login"));
        UserAccount changed = accounts.findById(target.getId()).orElseThrow();
        assertThat(changed.isPasswordChangeRequired()).isFalse();
        assertThat(changed.getCredentialsVersion()).isEqualTo(2);
        failedLogin(target, TEMPORARY);
        MockHttpSession finalSession = login(target, NEW_PASSWORD);
        mvc.perform(get("/accounts").session(finalSession)).andExpect(status().isOk());
    }

    @Test
    void failedConfirmationCommitsLockCountersAndNeverChangesTargetCredentials() throws Exception {
        UserAccount operator = account(RoleCode.HR);
        UserAccount target = account(RoleCode.EMPLOYEE);
        MockHttpSession session = login(operator, ORIGINAL);
        for (int attempt = 0; attempt < 5; attempt++) {
            mvc.perform(resetRequest(target, TEMPORARY, "wrong confirmation").session(session).with(csrf()))
                    .andExpect(status().isBadRequest()).andExpect(content().string(not(containsString(TEMPORARY))))
                    .andExpect(content().string(not(containsString("wrong confirmation"))));
        }
        UserAccount locked = accounts.findById(operator.getId()).orElseThrow();
        assertThat(locked.getFailedLoginAttempts()).isEqualTo(5);
        assertThat(locked.isAccountLocked()).isTrue();
        assertThat(accounts.findById(target.getId()).orElseThrow().getPasswordHash()).isEqualTo(target.getPasswordHash());
        assertThat(resetCount(target)).isZero();
        mvc.perform(get("/accounts").session(session)).andExpect(redirectedUrlPattern("**/login"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='REAUTHENTICATION_FAILURE'", Long.class, operator.getId())).isEqualTo(5);
    }

    @Test
    void resetClearsLockoutButDoesNotEnableDisabledAccounts() throws Exception {
        MockHttpSession session = login(hr, ORIGINAL);
        for (boolean enabled : new boolean[]{true, false}) {
            UserAccount target = account(RoleCode.SYSTEM_ADMIN);
            jdbc.update("UPDATE user_accounts SET enabled=?, account_locked=true, failed_login_attempts=5 WHERE id=?", enabled, target.getId());
            mvc.perform(resetRequest(target, TEMPORARY, ORIGINAL).session(session).with(csrf())).andExpect(redirectedUrl("/accounts"));
            UserAccount reset = accounts.findById(target.getId()).orElseThrow();
            assertThat(reset.isEnabled()).isEqualTo(enabled);
            assertThat(reset.isAccountLocked()).isFalse();
            assertThat(reset.getFailedLoginAttempts()).isZero();
            if (enabled) { login(target, TEMPORARY); } else { failedLogin(target, TEMPORARY); }
        }
    }

    @Test
    void staleResetFormsCannotOverwriteNewCredentials() throws Exception {
        UserAccount target = account(RoleCode.EMPLOYEE);
        MockHttpSession session = login(hr, ORIGINAL);
        mvc.perform(resetRequest(target, TEMPORARY, ORIGINAL).session(session).with(csrf())).andExpect(redirectedUrl("/accounts"));
        mvc.perform(resetRequest(target, NEW_PASSWORD, ORIGINAL).session(session).with(csrf())).andExpect(status().isConflict());
        assertThat(resetCount(target)).isEqualTo(1);
        assertThat(encoder.matches(TEMPORARY, accounts.findById(target.getId()).orElseThrow().getPasswordHash())).isTrue();
    }

    @Test
    void auditFailureRollsBackPasswordAndSessionVersionChanges() throws Exception {
        UserAccount target = account(RoleCode.EMPLOYEE);
        MockHttpSession session = login(hr, ORIGINAL);
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT recovery_test_failure CHECK (action <> 'PASSWORD_RESET') NOT VALID");
        try {
            mvc.perform(resetRequest(target, TEMPORARY, ORIGINAL).session(session).with(csrf())).andExpect(status().isConflict());
            UserAccount unchanged = accounts.findById(target.getId()).orElseThrow();
            assertThat(unchanged.getPasswordHash()).isEqualTo(target.getPasswordHash());
            assertThat(unchanged.getCredentialsVersion()).isZero();
            assertThat(unchanged.isPasswordChangeRequired()).isFalse();
            assertThat(resetCount(target)).isZero();
        } finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT recovery_test_failure"); }
    }

    @Test
    void resetRequiresIdentityVerificationAndValidPasswords() throws Exception {
        UserAccount target = account(RoleCode.EMPLOYEE);
        MockHttpSession session = login(hr, ORIGINAL);
        mvc.perform(post("/accounts/{id}/reset", target.getId()).session(session).with(csrf())
                        .param("temporaryPassword", TEMPORARY).param("confirmPassword", TEMPORARY)
                        .param("operatorPassword", ORIGINAL).param("reason", "Fictional request").param("credentialsVersion", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(resetRequest(target, "short", ORIGINAL).session(session).with(csrf())).andExpect(status().isBadRequest());
        assertThat(resetCount(target)).isZero();
        mvc.perform(get("/login")).andExpect(content().string(containsString("Contact HR or System Admin")));
    }

    private MockHttpServletRequestBuilder resetRequest(UserAccount target, String password, String operatorPassword) {
        return post("/accounts/{id}/reset", target.getId()).param("temporaryPassword", password).param("confirmPassword", password)
                .param("operatorPassword", operatorPassword).param("reason", "Fictional recovery request REF-001")
                .param("identityVerified", "true").param("credentialsVersion", Long.toString(target.getCredentialsVersion()));
    }

    private MockHttpServletRequestBuilder createRequest(String username, String password, String operatorPassword) {
        return post("/accounts/new").param("username", username).param("temporaryPassword", password)
                .param("confirmPassword", password).param("operatorPassword", operatorPassword);
    }

    private MockHttpServletRequestBuilder changeRequest(String current, String password) {
        return post("/account/password").param("currentPassword", current).param("newPassword", password).param("confirmPassword", password);
    }

    private UserAccount account(RoleCode role) {
        UserAccount value = new UserAccount(null, unique(), null, encoder.encode(ORIGINAL));
        value.enable(); accounts.saveAndFlush(value);
        assignments.saveAndFlush(new UserRole(value, roles.findByCode(role).orElseThrow(), null));
        return value;
    }

    private MockHttpSession login(UserAccount account, String password) throws Exception {
        return (MockHttpSession) mvc.perform(post("/login").with(csrf()).param("username", account.getUsername()).param("password", password))
                .andExpect(redirectedUrl("/")).andReturn().getRequest().getSession(false);
    }

    private void failedLogin(UserAccount account, String password) throws Exception {
        mvc.perform(post("/login").with(csrf()).param("username", account.getUsername()).param("password", password))
                .andExpect(redirectedUrl("/login?error"));
    }

    private long resetCount(UserAccount target) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND action='PASSWORD_RESET'", Long.class, target.getId());
    }

    private void withSession(MockHttpSession session, Runnable operation) {
        SecurityContextHolder.setContext((SecurityContext) session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
        try { operation.run(); } finally { SecurityContextHolder.clearContext(); }
    }

    private static String unique() { return "fictional-" + UUID.randomUUID().toString().replace("-", ""); }
}
