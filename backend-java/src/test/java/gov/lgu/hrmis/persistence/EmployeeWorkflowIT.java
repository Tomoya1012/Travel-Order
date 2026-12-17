package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.employee.dto.EmployeeForm;
import gov.lgu.hrmis.employee.entity.Employee;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.employee.service.EmployeeService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.identity.entity.UserRole;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.organization.department.Department;
import gov.lgu.hrmis.organization.department.DepartmentRepository;
import gov.lgu.hrmis.organization.position.Position;
import gov.lgu.hrmis.organization.position.PositionRepository;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EmployeeWorkflowIT extends PostgresIntegrationTestSupport {
    private static final String PASSWORD = "Fictional employee testing password!";
    @Autowired MockMvc mvc;
    @Autowired EmployeeRepository employees;
    @Autowired EmployeeService service;
    @Autowired DepartmentRepository departments;
    @Autowired PositionRepository positions;
    @Autowired UserAccountRepository users;
    @Autowired UserRoleRepository assignments;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    private UserAccount hr;
    private Department department;
    private Position position;

    @BeforeAll
    void fictionalFixtures() {
        hr = account(RoleCode.HR);
        department = departments.saveAndFlush(new Department("FICTIONAL-HR", "Fictional Office"));
        position = positions.saveAndFlush(new Position("Fictional Position"));
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"HR", "SYSTEM_ADMIN"}, mode = EnumSource.Mode.EXCLUDE)
    void unrelatedRolesCannotReadOrWritePersonnelData(RoleCode role) throws Exception {
        MockHttpSession session = login(account(role));
        mvc.perform(get("/employees").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/employees/new").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/employees/{id}/edit", UUID.randomUUID()).session(session)).andExpect(status().isForbidden());
        long count = employees.count();
        mvc.perform(fields(post("/employees/new"), unique()).session(session).with(csrf()))
                .andExpect(status().isForbidden());
        withSession(session, () -> assertThatThrownBy(() -> service.list()).isInstanceOf(AccessDeniedException.class));
        assertThat(employees.count()).isEqualTo(count);
    }

    @Test
    void anonymousAndCsrfRequestsAreBlocked() throws Exception {
        mvc.perform(get("/employees")).andExpect(status().is3xxRedirection());
        MockHttpSession session = login(hr);
        long count = employees.count();
        mvc.perform(fields(post("/employees/new"), unique()).session(session)).andExpect(status().isForbidden());
        assertThat(employees.count()).isEqualTo(count);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"HR", "SYSTEM_ADMIN"})
    void authorizedRolesCreateEditDeactivateAndReactivateAnAuditedEmployee(RoleCode role) throws Exception {
        UserAccount operator = role == RoleCode.HR ? hr : account(role);
        MockHttpSession session = login(operator);
        mvc.perform(get("/").session(session)).andExpect(content().string(containsString("Manage employees")));
        mvc.perform(get("/employees/new").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        String number = unique();
        mvc.perform(fields(post("/employees/new"), "  " + number + "  ").session(session).with(csrf())
                        .param("salary", "12345.67").param("middleName", "   ").param("dateHired", "2026-01-12")
                        .param("employmentStatus", " Fictional status "))
                .andExpect(redirectedUrl("/employees"));
        Employee original = employees.findByEmployeeNo(number).orElseThrow();
        UserAccount linkedAccount = new UserAccount(original, unique(), null, encoder.encode(PASSWORD));
        linkedAccount.enable();
        users.saveAndFlush(linkedAccount);
        assertThat(original.getSalary()).isEqualByComparingTo("12345.67");
        assertThat(original.getMiddleName()).isNull();
        assertThat(original.getEmploymentStatus()).isEqualTo("Fictional status");
        assertThat(original.getDateHired()).hasToString("2026-01-12");
        mvc.perform(get("/employees").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString(number)))
                .andExpect(content().string(not(containsString("12345.67"))));
        mvc.perform(get("/employees/{id}/edit", original.getId()).session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"2026-01-12\"")))
                .andExpect(content().string(containsString("12345.67")));
        mvc.perform(fields(post("/employees/{id}/edit", original.getId()), number).session(session).with(csrf())
                        .param("version", "0").param("_active", "on").param("salary", ""))
                .andExpect(redirectedUrl("/employees"));
        Employee inactive = employees.findById(original.getId()).orElseThrow();
        assertThat(inactive.isActive()).isFalse();
        assertThat(inactive.getSalary()).isNull();
        assertThat(inactive.getVersion()).isEqualTo(1);
        assertThat(users.findByEmployee_Id(original.getId()).orElseThrow().getId()).isEqualTo(linkedAccount.getId());
        assertThat(users.findById(linkedAccount.getId()).orElseThrow().isEnabled()).isTrue();
        var event = jdbc.queryForMap("""
                SELECT actor_user_id, before_data->>'salary' AS old_salary, after_data->>'salary' AS new_salary
                FROM audit_logs WHERE entity_id = ? AND action = 'DEACTIVATED'
                """, original.getId());
        assertThat(event).containsEntry("actor_user_id", operator.getId()).containsEntry("old_salary", "12345.67")
                .containsEntry("new_salary", null);
        mvc.perform(fields(post("/employees/{id}/edit", original.getId()), number).session(session).with(csrf())
                        .param("version", "1").param("active", "true"))
                .andExpect(redirectedUrl("/employees"));
        assertThat(employees.findById(original.getId()).orElseThrow().isActive()).isTrue();
        assertThat(jdbc.queryForList("SELECT action FROM audit_logs WHERE entity_id = ?", String.class, original.getId()))
                .containsExactlyInAnyOrder("CREATED", "DEACTIVATED", "REACTIVATED");
    }

    @Test
    void duplicateNumbersAndStaleEditsDoNotOverwriteOrAudit() throws Exception {
        MockHttpSession session = login(hr);
        Employee original = create(session);
        long before = events();
        mvc.perform(fields(post("/employees/new"), original.getEmployeeNo()).session(session).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(events()).isEqualTo(before);
        mvc.perform(fields(post("/employees/{id}/edit", original.getId()), original.getEmployeeNo())
                        .session(session).with(csrf()).param("version", "0").param("active", "false"))
                .andExpect(redirectedUrl("/employees"));
        before = events();
        mvc.perform(fields(post("/employees/{id}/edit", original.getId()), original.getEmployeeNo())
                        .session(session).with(csrf()).param("version", "0").param("active", "true"))
                .andExpect(status().isConflict());
        assertThat(events()).isEqualTo(before);
        assertThat(employees.findById(original.getId()).orElseThrow().isActive()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "1.001", "1000000000000", "not-a-number"})
    void invalidSalaryCannotBeRoundedOrPersisted(String salary) throws Exception {
        MockHttpSession session = login(hr);
        long before = events();
        mvc.perform(fields(post("/employees/new"), unique()).session(session).with(csrf()).param("salary", salary))
                .andExpect(status().isBadRequest()).andExpect(model().attributeHasFieldErrors("employeeForm", "salary"));
        assertThat(events()).isEqualTo(before);
    }

    @Test
    void validationAlsoAppliesToDirectServiceCallsAndMalformedReferencesAreControlled() throws Exception {
        MockHttpSession session = login(hr);
        EmployeeForm invalid = new EmployeeForm();
        invalid.setEmployeeNo(unique()); invalid.setFirstName("Fictional"); invalid.setLastName("Person");
        invalid.setDepartmentId(department.getId()); invalid.setPositionId(position.getId());
        invalid.setSalary(new BigDecimal("-1"));
        withSession(session, () -> assertThatThrownBy(() -> service.create(invalid)).isInstanceOf(ConstraintViolationException.class));
        mvc.perform(post("/employees/new").session(session).with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(model().attributeHasFieldErrors("employeeForm", "employeeNo", "departmentId", "positionId", "lastName", "firstName"));
        mvc.perform(fields(post("/employees/new"), unique()).session(session).with(csrf()).param("dateHired", "invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/employees/{id}/edit", UUID.randomUUID()).session(session)).andExpect(status().isNotFound());
        mvc.perform(get("/employees/not-a-uuid/edit").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void newInactiveAssignmentsAreRejectedAndExistingAssignmentsCanBeRetained() throws Exception {
        MockHttpSession session = login(hr);
        Department closed = departments.saveAndFlush(new Department(unique(), "Closed fictional office"));
        Position retired = positions.saveAndFlush(new Position("Retired fictional position"));
        Employee employee = employees.saveAndFlush(new Employee(unique(), closed, retired, "Person", "Fictional", null, null, null, null, null));
        closed.revise(closed.getCode(), closed.getName(), false); departments.saveAndFlush(closed);
        retired.revise(retired.getTitle(), false); positions.saveAndFlush(retired);
        mvc.perform(post("/employees/new").session(session).with(csrf()).param("employeeNo", unique())
                        .param("departmentId", closed.getId().toString()).param("positionId", position.getId().toString())
                        .param("lastName", "Person").param("firstName", "Fictional"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/employees/new").session(session).with(csrf()).param("employeeNo", unique())
                        .param("departmentId", department.getId().toString()).param("positionId", retired.getId().toString())
                        .param("lastName", "Person").param("firstName", "Fictional"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/employees/{id}/edit", employee.getId()).session(session))
                .andExpect(status().isOk()).andExpect(content().string(containsString("inactive, current assignment")));
        mvc.perform(post("/employees/{id}/edit", employee.getId()).session(session).with(csrf())
                        .param("employeeNo", employee.getEmployeeNo()).param("departmentId", closed.getId().toString())
                        .param("positionId", retired.getId().toString()).param("firstName", "Updated Fictional")
                        .param("lastName", "Person").param("version", "0"))
                .andExpect(redirectedUrl("/employees"));
    }

    @Test
    void auditFailureRollsBackEmployeeCreation() throws Exception {
        MockHttpSession session = login(hr);
        String number = unique();
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT employee_test_failure CHECK (entity_type <> 'EMPLOYEE') NOT VALID");
        try {
            long before = employees.count();
            mvc.perform(fields(post("/employees/new"), number).session(session).with(csrf())).andExpect(status().isConflict());
            assertThat(employees.count()).isEqualTo(before);
            assertThat(employees.findByEmployeeNo(number)).isEmpty();
        } finally {
            jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT employee_test_failure");
        }
    }

    private MockHttpServletRequestBuilder fields(MockHttpServletRequestBuilder request, String number) {
        return request.param("employeeNo", number).param("departmentId", department.getId().toString())
                .param("positionId", position.getId().toString()).param("lastName", "Person").param("firstName", "Fictional");
    }

    private Employee create(MockHttpSession session) throws Exception {
        String number = unique();
        mvc.perform(fields(post("/employees/new"), number).session(session).with(csrf())).andExpect(redirectedUrl("/employees"));
        return employees.findByEmployeeNo(number).orElseThrow();
    }

    private UserAccount account(RoleCode role) {
        UserAccount value = new UserAccount(null, unique(), null, encoder.encode(PASSWORD));
        value.enable(); users.saveAndFlush(value);
        assignments.saveAndFlush(new UserRole(value, roles.findByCode(role).orElseThrow(), null));
        return value;
    }

    private MockHttpSession login(UserAccount value) throws Exception {
        return (MockHttpSession) mvc.perform(post("/login").with(csrf()).param("username", value.getUsername()).param("password", PASSWORD))
                .andExpect(redirectedUrl("/")).andReturn().getRequest().getSession(false);
    }

    private void withSession(MockHttpSession session, Runnable operation) {
        SecurityContextHolder.setContext((SecurityContext) session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
        try { operation.run(); } finally { SecurityContextHolder.clearContext(); }
    }

    private long events() { return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_type = 'EMPLOYEE'", Long.class); }
    private String unique() { return "FICTIONAL-" + UUID.randomUUID().toString().replace("-", ""); }
}
