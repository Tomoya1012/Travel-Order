package gov.lgu.hrmis.persistence;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;

import gov.lgu.hrmis.employee.entity.Employee;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.identity.entity.AuthorityType;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.entity.SigningAuthority;
import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.identity.entity.UserRole;
import gov.lgu.hrmis.identity.repository.RoleRepository;
import gov.lgu.hrmis.identity.repository.SigningAuthorityRepository;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import gov.lgu.hrmis.organization.department.Department;
import gov.lgu.hrmis.organization.department.DepartmentRepository;
import gov.lgu.hrmis.organization.position.Position;
import gov.lgu.hrmis.organization.position.PositionRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
class IdentityPersistenceIT extends PostgresIntegrationTestSupport {

    private static final LocalDate EFFECTIVE_DATE = LocalDate.of(2026, 9, 8);
    private static final String UNUSED_PASSWORD_HASH =
            new BCryptPasswordEncoder(4).encode(UUID.randomUUID().toString());

    @Autowired private DepartmentRepository departments;
    @Autowired private PositionRepository positions;
    @Autowired private EmployeeRepository employees;
    @Autowired private UserAccountRepository users;
    @Autowired private RoleRepository roles;
    @Autowired private UserRoleRepository userRoles;
    @Autowired private SigningAuthorityRepository signingAuthorities;
    @Autowired private TestEntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Flyway flyway;

    @Test
    void migrationsValidateAndSeedOnlyTheSixSystemRoles() {
        flyway.validate();
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(roles.findAll()).extracting(role -> role.getCode())
                .containsExactlyInAnyOrder(RoleCode.EMPLOYEE, RoleCode.DEPARTMENT_HEAD,
                        RoleCode.HR, RoleCode.MAYOR, RoleCode.VICE_MAYOR, RoleCode.SYSTEM_ADMIN);
        assertThat(departments.count()).isZero();
        assertThat(positions.count()).isZero();
        assertThat(employees.count()).isZero();
        assertThat(users.count()).isZero();
        assertThat(userRoles.count()).isZero();
        assertThat(signingAuthorities.count()).isZero();
    }

    @Test
    void identitiesAndExplicitRoleAssignmentsRoundTripWithoutImplicitSigningAuthority() {
        UserAccount administrator = persistEmployeeAccount();
        var employeeRole = roles.findByCode(RoleCode.EMPLOYEE).orElseThrow();
        var adminRole = roles.findByCode(RoleCode.SYSTEM_ADMIN).orElseThrow();
        userRoles.save(new UserRole(administrator, employeeRole, null));
        userRoles.save(new UserRole(administrator, adminRole, administrator));

        UserAccount departmentHead = users.save(new UserAccount(null, "fictional.head", null,
                UNUSED_PASSWORD_HASH));
        userRoles.save(new UserRole(departmentHead,
                roles.findByCode(RoleCode.DEPARTMENT_HEAD).orElseThrow(), administrator));
        SigningAuthority authority = signingAuthorities.save(new SigningAuthority(
                AuthorityType.DEPARTMENT_HEAD, departmentHead, administrator.getEmployee().getDepartment(),
                EFFECTIVE_DATE, EFFECTIVE_DATE));
        entityManager.flush();
        UUID authorityId = authority.getId();
        UUID administratorId = administrator.getId();
        UUID headId = departmentHead.getId();
        UUID departmentId = administrator.getEmployee().getDepartment().getId();
        entityManager.clear();

        UserAccount loaded = users.findByUsername("fictional.employee").orElseThrow();
        assertThat(loaded.getId()).isEqualTo(administratorId);
        assertThat(loaded.isEnabled()).isFalse();
        assertThat(loaded.getEmployee().getEmployeeNo()).isEqualTo("FICTIONAL-001");
        assertThat(loaded.getEmployee().getDepartment().getCode()).isEqualTo("TEST-OFFICE");
        assertThat(loaded.getEmployee().getPosition().getTitle()).isEqualTo("Fictional Position");
        assertThat(loaded.getEmployee().getSalary()).isEqualByComparingTo("25000.25");
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        assertThat(loaded.getPasswordChangedAt()).isNotNull();
        assertThat(userRoles.findAllByUser_Id(administratorId))
                .extracting(assignment -> assignment.getRole().getCode())
                .containsExactlyInAnyOrder(RoleCode.EMPLOYEE, RoleCode.SYSTEM_ADMIN);
        assertThat(signingAuthorities.findAllByUser_Id(administratorId)).isEmpty();

        var headAssignment = userRoles.findAllByUser_Id(headId).getFirst();
        assertThat(headAssignment.getAssignedBy().getId()).isEqualTo(administratorId);
        assertThat(headAssignment.getAssignedAt()).isNotNull();
        SigningAuthority loadedAuthority = signingAuthorities.findById(authorityId).orElseThrow();
        assertThat(loadedAuthority.getUser().getId()).isEqualTo(headId);
        assertThat(loadedAuthority.getDepartment().getId()).isEqualTo(departmentId);
        assertThat(loadedAuthority.getEffectiveFrom()).isEqualTo(EFFECTIVE_DATE);
        assertThat(loadedAuthority.getEffectiveTo()).isEqualTo(EFFECTIVE_DATE);
        assertThat(loadedAuthority.getCreatedAt()).isNotNull();
        assertThat(signingAuthorities.findActiveByTypeAndDepartment(
                AuthorityType.DEPARTMENT_HEAD, departmentId, EFFECTIVE_DATE))
                .extracting(SigningAuthority::getId).containsExactly(authorityId);
        assertThat(signingAuthorities.findActiveByTypeAndDepartment(
                AuthorityType.DEPARTMENT_HEAD, departmentId, EFFECTIVE_DATE.minusDays(1))).isEmpty();
        assertThat(signingAuthorities.findActiveByTypeAndDepartment(
                AuthorityType.DEPARTMENT_HEAD, departmentId, EFFECTIVE_DATE.plusDays(1))).isEmpty();
        assertThat(signingAuthorities.findActiveByTypeAndDepartment(
                AuthorityType.DEPARTMENT_HEAD, UUID.randomUUID(), EFFECTIVE_DATE)).isEmpty();
    }

    @Test
    void duplicateEmployeeNumbersAreRejectedByPostgres() {
        Employee existing = persistEmployeeAccount().getEmployee();
        assertDatabaseRejects("23505", () -> jdbc.update("""
                INSERT INTO employees (employee_no, department_id, position_id, last_name, first_name)
                VALUES (?, ?, ?, ?, ?)
                """, existing.getEmployeeNo(), existing.getDepartment().getId(),
                existing.getPosition().getId(), "Fictional", "Duplicate"));
    }

    @Test
    void duplicateUsernamesAreRejectedByPostgres() {
        UserAccount existing = persistEmployeeAccount();
        assertDatabaseRejects("23505", () -> jdbc.update("""
                INSERT INTO user_accounts (username, password_hash) VALUES (?, ?)
                """, existing.getUsername(), UNUSED_PASSWORD_HASH));
    }

    @Test
    void duplicateRoleAssignmentsAreRejectedByPostgres() {
        UserAccount account = persistEmployeeAccount();
        var role = roles.findByCode(RoleCode.EMPLOYEE).orElseThrow();
        userRoles.saveAndFlush(new UserRole(account, role, null));
        assertDatabaseRejects("23505", () -> jdbc.update("""
                INSERT INTO user_roles (user_id, role_id) VALUES (?, ?)
                """, account.getId(), role.getId()));
    }

    @Test
    void employeesWithoutADepartmentAreRejectedByPostgres() {
        Position position = positions.saveAndFlush(new Position("Fictional Position"));
        assertDatabaseRejects("23502", () -> jdbc.update("""
                INSERT INTO employees (employee_no, position_id, last_name, first_name)
                VALUES (?, ?, ?, ?)
                """, "FICTIONAL-NO-OFFICE", position.getId(), "Fictional", "Unassigned"));
    }

    @ParameterizedTest(name = "reject {0} from {1} through {2} without department")
    @CsvSource({
            "DEPARTMENT_HEAD, 2026-09-08, 2026-09-08",
            "MAYOR, 2026-09-08, 2026-09-07"
    })
    void invalidAuthorityScopeOrDateRangeIsRejectedByPostgres(
            String authorityType, LocalDate effectiveFrom, LocalDate effectiveTo) {
        UserAccount account = persistEmployeeAccount();
        assertDatabaseRejects("23514", () -> jdbc.update("""
                INSERT INTO signing_authorities (authority_type, user_id, effective_from, effective_to)
                VALUES (?, ?, ?, ?)
                """, authorityType, account.getId(), effectiveFrom, effectiveTo));
    }

    private UserAccount persistEmployeeAccount() {
        Department department = departments.save(new Department("TEST-OFFICE", "Fictional Office"));
        Position position = positions.save(new Position("Fictional Position"));
        Employee employee = employees.save(new Employee("FICTIONAL-001", department, position,
                "Fictional", "Employee", null, null, new BigDecimal("25000.25"),
                "TEST_ONLY", LocalDate.of(2026, 1, 1)));
        return users.saveAndFlush(new UserAccount(employee, "fictional.employee", null,
                UNUSED_PASSWORD_HASH));
    }

    private static void assertDatabaseRejects(String sqlState, Executable operation) {
        DataIntegrityViolationException failure = assertThrows(DataIntegrityViolationException.class, operation);
        assertThat(failure.getMostSpecificCause()).isInstanceOf(SQLException.class);
        assertThat(((SQLException) failure.getMostSpecificCause()).getSQLState()).isEqualTo(sqlState);
    }
}
