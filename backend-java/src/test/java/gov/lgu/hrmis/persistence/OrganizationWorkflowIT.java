package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.identity.bootstrap.BootstrapAdminService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.identity.entity.UserRole;
import gov.lgu.hrmis.identity.repository.RoleRepository;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import gov.lgu.hrmis.organization.department.Department;
import gov.lgu.hrmis.organization.department.DepartmentForm;
import gov.lgu.hrmis.organization.department.DepartmentRepository;
import gov.lgu.hrmis.organization.department.DepartmentService;
import gov.lgu.hrmis.organization.position.Position;
import gov.lgu.hrmis.organization.position.PositionRepository;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises committed application transactions, session authentication and actual rendered templates. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrganizationWorkflowIT extends PostgresIntegrationTestSupport {

    private static final String ADMIN_USERNAME = "fictional.workflow.admin";
    private static final String PASSWORD = "Fictional integration password 2026!";

    @Autowired private MockMvc mvc;
    @Autowired private BootstrapAdminService bootstrap;
    @Autowired private DepartmentService departmentService;
    @Autowired private DepartmentRepository departments;
    @Autowired private PositionRepository positions;
    @Autowired private UserAccountRepository users;
    @Autowired private RoleRepository roles;
    @Autowired private UserRoleRepository assignments;
    @Autowired private PasswordEncoder passwords;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Flyway flyway;

    private UUID administratorId;

    @BeforeAll
    void provisionFirstAdministratorInAnUnseededDatabase() {
        flyway.validate();
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(users.count()).isZero();
        assertThat(departments.count()).isZero();
        assertThat(positions.count()).isZero();
        assertThat(roles.count()).isEqualTo(6);
        assertThatThrownBy(() -> bootstrap.createInitialAdministrator(ADMIN_USERNAME, "short"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> bootstrap.createInitialAdministrator("invalid name", PASSWORD))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(users.count()).isZero();
        assertThat(auditCount()).isZero();
        administratorId = bootstrap.createInitialAdministrator(ADMIN_USERNAME, PASSWORD);
    }

    @Test
    void bootstrapEnablesOnlyTheAdministratorRoleAndRefusesToReplaceExistingAccounts() {
        UserAccount administrator = users.findById(administratorId).orElseThrow();
        assertThat(administrator.isEnabled()).isTrue();
        assertThat(administrator.isAccountLocked()).isFalse();
        assertThat(administrator.getPasswordHash()).startsWith("{bcrypt}");
        assertThat(passwords.matches(PASSWORD, administrator.getPasswordHash())).isTrue();
        assertThat(jdbc.queryForList("""
                SELECT r.code FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = ?
                """, String.class, administratorId)).containsExactly(RoleCode.SYSTEM_ADMIN.name());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM signing_authorities WHERE user_id = ?",
                Long.class, administratorId)).isZero();
        long eventsBefore = auditCount();
        assertThatThrownBy(() -> bootstrap.createInitialAdministrator("replacement.admin", PASSWORD))
                .isInstanceOf(IllegalStateException.class);
        assertThat(users.findByUsername("replacement.admin")).isEmpty();
        assertThat(users.findById(administratorId).orElseThrow().getPasswordHash())
                .isEqualTo(administrator.getPasswordHash());
        assertThat(auditCount()).isEqualTo(eventsBefore);
        assertThat(jdbc.queryForList("SELECT action FROM audit_logs WHERE entity_id = ?", String.class,
                administratorId)).contains("ACCOUNT_BOOTSTRAPPED", "ROLE_ASSIGNED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE before_data::text LIKE ? OR after_data::text LIKE ?
                """, Long.class, "%" + PASSWORD + "%", "%" + PASSWORD + "%")).isZero();
    }

    @Test
    void loginAndAdministrativeWritesRequireCsrfAndLogoutInvalidatesTheSession() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(get("/admin/departments")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
        mvc.perform(post("/login").param("username", ADMIN_USERNAME).param("password", PASSWORD))
                .andExpect(status().isForbidden()).andExpect(unauthenticated());

        MockHttpSession session = login(ADMIN_USERNAME);
        mvc.perform(get("/").session(session)).andExpect(status().isOk());
        long recordsBefore = departments.count();
        mvc.perform(post("/admin/departments/new").session(session)
                        .param("code", unique("CSRF")).param("name", "Rejected without CSRF"))
                .andExpect(status().isForbidden());
        assertThat(departments.count()).isEqualTo(recordsBefore);
        mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(redirectedUrl("/login?logout")).andExpect(unauthenticated());
        assertThat(session.isInvalid()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = "SYSTEM_ADMIN", mode = EnumSource.Mode.EXCLUDE)
    void businessRolesCannotReadOrChangeAdministrativeMasterData(RoleCode role) throws Exception {
        UserAccount account = provisionAccount(role, true);
        MockHttpSession session = login(account.getUsername());
        long eventsBefore = auditCount();
        for (String resource : new String[] {"departments", "positions"}) {
            mvc.perform(get("/admin/" + resource).session(session)).andExpect(status().isForbidden());
            mvc.perform(post("/admin/" + resource + "/new").session(session).with(csrf())
                            .param("code", unique("FORBIDDEN")).param("name", "Unauthorized")
                            .param("title", "Unauthorized"))
                    .andExpect(status().isForbidden());
        }
        withSessionAuthentication(session, () -> assertThatThrownBy(() -> departmentService.list())
                .isInstanceOf(AccessDeniedException.class));
        assertThat(auditCount()).isEqualTo(eventsBefore);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "locked", "role removed"})
    void existingSessionsLoseAccessWhenTheirAccountOrRoleChanges(String change) throws Exception {
        UserAccount account = provisionAccount(RoleCode.SYSTEM_ADMIN, true);
        MockHttpSession session = login(account.getUsername());
        mvc.perform(get("/admin/departments").session(session)).andExpect(status().isOk());
        switch (change) {
            case "disabled" -> jdbc.update("UPDATE user_accounts SET enabled = false WHERE id = ?", account.getId());
            case "locked" -> jdbc.update("UPDATE user_accounts SET account_locked = true WHERE id = ?", account.getId());
            case "role removed" -> jdbc.update("DELETE FROM user_roles WHERE user_id = ?", account.getId());
            default -> throw new AssertionError("Unexpected account mutation");
        }
        mvc.perform(get("/admin/departments").session(session)).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login")).andExpect(unauthenticated());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void departmentFormsCreateEditDeactivateAndReactivateWithActorAndSnapshots() throws Exception {
        MockHttpSession session = login(ADMIN_USERNAME);
        mvc.perform(get("/admin/departments/new").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        String code = unique("OFFICE");
        String originalName = "Fictional <script>alert('x')</script> Office";
        Department department = createDepartment(session, code, originalName);
        mvc.perform(get("/admin/departments").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString(code)))
                .andExpect(content().string(not(containsString("<script>alert('x')</script>"))));
        mvc.perform(get("/admin/departments/{id}/edit", department.getId()).session(session))
                .andExpect(status().isOk()).andExpect(content().string(containsString("name=\"version\"")));

        mvc.perform(post("/admin/departments/{id}/edit", department.getId()).session(session).with(csrf())
                        .header("User-Agent", "OrganizationWorkflowIT")
                        .param("code", code).param("name", "Renamed Fictional Office")
                        .param("active", "false").param("version", Long.toString(department.getVersion())))
                .andExpect(redirectedUrl("/admin/departments"));
        Department inactive = departments.findById(department.getId()).orElseThrow();
        assertThat(inactive.isActive()).isFalse();
        assertThat(inactive.getName()).isEqualTo("Renamed Fictional Office");
        assertThat(inactive.getVersion()).isEqualTo(department.getVersion() + 1);
        var event = jdbc.queryForMap("""
                SELECT actor_user_id, before_data ->> 'name' AS old_name,
                    after_data ->> 'name' AS new_name, after_data ->> 'active' AS active,
                    after_data ->> 'version' AS version, user_agent
                FROM audit_logs WHERE entity_id = ? AND action = 'DEACTIVATED'
                """, department.getId());
        assertThat(event).containsEntry("actor_user_id", administratorId)
                .containsEntry("old_name", originalName).containsEntry("new_name", inactive.getName())
                .containsEntry("active", "false").containsEntry("version", Long.toString(inactive.getVersion()))
                .containsEntry("user_agent", "OrganizationWorkflowIT");

        mvc.perform(post("/admin/departments/{id}/edit", department.getId()).session(session).with(csrf())
                        .param("code", code).param("name", inactive.getName()).param("active", "true")
                        .param("version", Long.toString(inactive.getVersion())))
                .andExpect(redirectedUrl("/admin/departments"));
        assertThat(departments.findById(department.getId()).orElseThrow().isActive()).isTrue();
        assertThat(entityActions(department.getId())).containsExactlyInAnyOrder("CREATED", "DEACTIVATED", "REACTIVATED");
    }

    @Test
    void positionFormsPersistEditsAndRejectStaleVersionsWithoutWritingAnAuditEvent() throws Exception {
        MockHttpSession session = login(ADMIN_USERNAME);
        mvc.perform(get("/admin/positions/new").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        String title = unique("Fictional Position");
        mvc.perform(post("/admin/positions/new").session(session).with(csrf()).param("title", title))
                .andExpect(redirectedUrl("/admin/positions"));
        UUID id = jdbc.queryForObject("SELECT id FROM positions WHERE title = ?", UUID.class, title);
        Position original = positions.findById(id).orElseThrow();
        mvc.perform(get("/admin/positions").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString(title)));
        mvc.perform(get("/admin/positions/{id}/edit", id).session(session)).andExpect(status().isOk());
        mvc.perform(post("/admin/positions/{id}/edit", id).session(session).with(csrf())
                        .param("title", "Revised " + title).param("active", "false")
                        .param("version", Long.toString(original.getVersion())))
                .andExpect(redirectedUrl("/admin/positions"));
        long eventsBefore = auditCount();
        mvc.perform(post("/admin/positions/{id}/edit", id).session(session).with(csrf())
                        .param("title", "Stale replacement").param("active", "true")
                        .param("version", Long.toString(original.getVersion())))
                .andExpect(status().isConflict()).andExpect(model().attributeHasErrors("positionForm"));
        Position actual = positions.findById(id).orElseThrow();
        assertThat(actual.getTitle()).isEqualTo("Revised " + title);
        assertThat(actual.isActive()).isFalse();
        assertThat(actual.getVersion()).isEqualTo(original.getVersion() + 1);
        assertThat(auditCount()).isEqualTo(eventsBefore);
        assertThat(entityActions(id)).containsExactlyInAnyOrder("CREATED", "DEACTIVATED");
    }

    @Test
    void duplicateDepartmentsAndStaleEditsReturnConflictAndLeaveCommittedStateUnchanged() throws Exception {
        MockHttpSession session = login(ADMIN_USERNAME);
        String code = unique("CONFLICT");
        Department department = createDepartment(session, code, "Original Office");
        long eventsBefore = auditCount();
        mvc.perform(post("/admin/departments/new").session(session).with(csrf())
                        .param("code", code).param("name", "Duplicate Office"))
                .andExpect(status().isConflict()).andExpect(model().attributeHasErrors("departmentForm"));
        assertThat(auditCount()).isEqualTo(eventsBefore);
        mvc.perform(post("/admin/departments/{id}/edit", department.getId()).session(session).with(csrf())
                        .param("code", code).param("name", "First Update").param("active", "true")
                        .param("version", Long.toString(department.getVersion())))
                .andExpect(redirectedUrl("/admin/departments"));
        eventsBefore = auditCount();
        mvc.perform(post("/admin/departments/{id}/edit", department.getId()).session(session).with(csrf())
                        .param("code", code).param("name", "Stale Update").param("active", "false")
                        .param("version", Long.toString(department.getVersion())))
                .andExpect(status().isConflict());
        assertThat(departments.findById(department.getId()).orElseThrow().getName()).isEqualTo("First Update");
        assertThat(auditCount()).isEqualTo(eventsBefore);
    }

    @Test
    void invalidFormsAndMissingRecordsReturnControlledErrorsWithoutDatabaseWrites() throws Exception {
        MockHttpSession session = login(ADMIN_USERNAME);
        long departmentsBefore = departments.count();
        long positionsBefore = positions.count();
        long eventsBefore = auditCount();
        mvc.perform(post("/admin/departments/new").session(session).with(csrf())
                        .param("code", "   ").param("name", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(model().attributeHasFieldErrors("departmentForm", "code", "name"));
        mvc.perform(post("/admin/positions/new").session(session).with(csrf()).param("title", " "))
                .andExpect(status().isBadRequest())
                .andExpect(model().attributeHasFieldErrors("positionForm", "title"));
        mvc.perform(get("/admin/departments/{id}/edit", UUID.randomUUID()).session(session))
                .andExpect(status().isNotFound());
        mvc.perform(get("/admin/positions/{id}/edit", UUID.randomUUID()).session(session))
                .andExpect(status().isNotFound());
        assertThat(departments.count()).isEqualTo(departmentsBefore);
        assertThat(positions.count()).isEqualTo(positionsBefore);
        assertThat(auditCount()).isEqualTo(eventsBefore);
    }

    @Test
    void auditDatabaseFailureRollsBackTheDepartmentWriteInTheSameTransaction() throws Exception {
        MockHttpSession session = login(ADMIN_USERNAME);
        String code = unique("ROLLBACK");
        String constraint = "reject_it_" + UUID.randomUUID().toString().replace("-", "");
        DepartmentForm form = new DepartmentForm();
        form.setCode(code);
        form.setName("Fictional transaction rollback");
        long eventsBefore = auditCount();
        // Both identifiers are generated here. The constraint rejects only this test's audit event.
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT " + constraint
                + " CHECK (entity_type <> 'DEPARTMENT' OR after_data ->> 'code' IS DISTINCT FROM '" + code + "')");
        try {
            withSessionAuthentication(session, () -> assertThatThrownBy(() -> departmentService.create(form))
                    .isInstanceOf(DataIntegrityViolationException.class));
            assertThat(departments.findByCode(code)).isEmpty();
            assertThat(auditCount()).isEqualTo(eventsBefore);
        } finally {
            jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT " + constraint);
        }
    }

    @Test
    void auditHistoryRejectsUpdatesAndDeletesThroughOrdinarySql() {
        long eventsBefore = auditCount();
        UUID eventId = jdbc.queryForObject("""
                SELECT id FROM audit_logs WHERE entity_id = ? AND action = 'ACCOUNT_BOOTSTRAPPED'
                """, UUID.class, administratorId);
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_logs SET action = 'TAMPERED' WHERE id = ?", eventId))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_logs WHERE id = ?", eventId))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE audit_logs"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT action FROM audit_logs WHERE id = ?", String.class, eventId))
                .isEqualTo("ACCOUNT_BOOTSTRAPPED");
        assertThat(auditCount()).isEqualTo(eventsBefore);
    }

    @Test
    void failedLoginsCommitAndSuccessfulLoginResetsTheCounter() throws Exception {
        UserAccount account = provisionAccount(RoleCode.EMPLOYEE, true);
        failedLogin(account.getUsername(), "wrong password");
        failedLogin(account.getUsername(), "another wrong password");
        assertThat(users.findById(account.getId()).orElseThrow().getFailedLoginAttempts()).isEqualTo(2);
        login(account.getUsername());
        UserAccount actual = users.findById(account.getId()).orElseThrow();
        assertThat(actual.getFailedLoginAttempts()).isZero();
        assertThat(actual.getLastLoginAt()).isNotNull();
        assertThat(actual.isAccountLocked()).isFalse();
        assertThat(entityActions(account.getId())).containsExactlyInAnyOrder("LOGIN_FAILURE", "LOGIN_FAILURE", "LOGIN_SUCCESS");
    }

    @Test
    void concurrentFailedLoginsDoNotLoseAttemptsAndLockedAccountsRejectCorrectPasswords() throws Exception {
        UserAccount account = provisionAccount(RoleCode.EMPLOYEE, true);
        CountDownLatch ready = new CountDownLatch(5);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(5)) {
            var attempts = new ArrayList<Future<?>>();
            for (int attempt = 0; attempt < 5; attempt++) {
                attempts.add(executor.submit(() -> {
                    ready.countDown();
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    failedLogin(account.getUsername(), "wrong concurrent password");
                    return null;
                }));
            }
            try {
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                start.countDown();
            }
            for (Future<?> attempt : attempts) {
                attempt.get(30, TimeUnit.SECONDS);
            }
        }
        UserAccount locked = users.findById(account.getId()).orElseThrow();
        assertThat(locked.getFailedLoginAttempts()).isEqualTo(5);
        assertThat(locked.isAccountLocked()).isTrue();
        assertThat(locked.getLastLoginAt()).isNull();
        failedLogin(account.getUsername(), PASSWORD);
        assertThat(users.findById(account.getId()).orElseThrow().getFailedLoginAttempts()).isEqualTo(5);
        assertThat(entityActions(account.getId())).containsOnly("LOGIN_FAILURE", "ACCOUNT_LOCKED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs WHERE entity_id = ? AND action = 'ACCOUNT_LOCKED'
                """, Long.class, account.getId())).isEqualTo(1);
    }

    @Test
    void disabledAndUnknownAccountsCannotAuthenticate() throws Exception {
        UserAccount account = provisionAccount(RoleCode.SYSTEM_ADMIN, false);
        failedLogin(account.getUsername(), PASSWORD);
        failedLogin(unique("unknown"), PASSWORD);
        assertThat(users.findById(account.getId()).orElseThrow().getLastLoginAt()).isNull();
    }

    private MockHttpSession login(String username) throws Exception {
        var result = mvc.perform(post("/login").with(csrf())
                        .param("username", username).param("password", PASSWORD))
                .andExpect(redirectedUrl("/"))
                .andExpect(authenticated().withUsername(username)).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private void failedLogin(String username, String password) throws Exception {
        mvc.perform(post("/login").with(csrf()).param("username", username).param("password", password))
                .andExpect(redirectedUrl("/login?error")).andExpect(unauthenticated());
    }

    private Department createDepartment(MockHttpSession session, String code, String name) throws Exception {
        mvc.perform(post("/admin/departments/new").session(session).with(csrf())
                        .param("code", code).param("name", name))
                .andExpect(redirectedUrl("/admin/departments"));
        return departments.findByCode(code).orElseThrow();
    }

    private UserAccount provisionAccount(RoleCode role, boolean enabled) {
        UserAccount account = new UserAccount(null, unique("fictional"), null, passwords.encode(PASSWORD));
        if (enabled) {
            account.enable();
        }
        account = users.saveAndFlush(account);
        assignments.saveAndFlush(new UserRole(account, roles.findByCode(role).orElseThrow(), null));
        return account;
    }

    private long auditCount() {
        return jdbc.queryForObject("SELECT count(*) FROM audit_logs", Long.class);
    }

    private java.util.List<String> entityActions(UUID entityId) {
        return jdbc.queryForList("SELECT action FROM audit_logs WHERE entity_id = ?", String.class, entityId);
    }

    private void withSessionAuthentication(MockHttpSession session, Runnable operation) {
        var context = (SecurityContext) session.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        SecurityContextHolder.setContext(context);
        try {
            operation.run();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "");
    }
}
