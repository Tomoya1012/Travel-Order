package gov.lgu.hrmis.organization;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.organization.department.Department;
import gov.lgu.hrmis.organization.department.DepartmentForm;
import gov.lgu.hrmis.organization.department.DepartmentRepository;
import gov.lgu.hrmis.organization.department.DepartmentService;
import gov.lgu.hrmis.organization.position.Position;
import gov.lgu.hrmis.organization.position.PositionForm;
import gov.lgu.hrmis.organization.position.PositionRepository;
import gov.lgu.hrmis.organization.position.PositionService;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.beanvalidation.MethodValidationPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringJUnitConfig(OrganizationServiceTest.TestConfiguration.class)
class OrganizationServiceTest {

    @Autowired
    private DepartmentService departments;

    @Autowired
    private PositionService positions;

    @MockitoBean
    private DepartmentRepository departmentRepository;

    @MockitoBean
    private PositionRepository positionRepository;

    @MockitoBean
    private AuditService audit;

    @BeforeEach
    void administrator() {
        reset(departmentRepository, positionRepository, audit);
        authenticate("SYSTEM_ADMIN");
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"EMPLOYEE", "DEPARTMENT_HEAD", "HR", "MAYOR", "VICE_MAYOR"})
    void nonAdministratorsCannotInvokeAnyMasterDataOperation(String role) {
        authenticate(role);
        UUID id = UUID.randomUUID();
        DepartmentForm department = department("TEST", "Fictional Office");
        department.setVersion(0L);
        PositionForm position = position("Fictional Officer");
        position.setVersion(0L);

        assertThatThrownBy(() -> departments.list()).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> departments.get(id)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> departments.create(department)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> departments.update(id, department)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> positions.list()).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> positions.get(id)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> positions.create(position)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> positions.update(id, position)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(departmentRepository, positionRepository, audit);
    }

    @Test
    void serviceBoundaryRejectsBlankOversizedAndUnversionedInput() {
        assertThatThrownBy(() -> departments.create(department("  ", "Fictional Office")))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> departments.create(department("X".repeat(51), "Fictional Office")))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> departments.create(department("TEST", "X".repeat(201))))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> positions.create(position("\t\n")))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> positions.create(position("X".repeat(201))))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> departments.update(UUID.randomUUID(), department("TEST", "Fictional Office")))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> positions.update(UUID.randomUUID(), position("Fictional Officer")))
                .isInstanceOf(ConstraintViolationException.class);
        verifyNoInteractions(departmentRepository, positionRepository, audit);
    }

    @Test
    void trimmedDepartmentIsCreatedWithAnAuditSnapshot() {
        UUID id = UUID.randomUUID();
        when(departmentRepository.saveAndFlush(any(Department.class))).thenAnswer(invocation -> {
            Department saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", id);
            return saved;
        });

        var saved = departments.create(department("  Test  ", " Fictional Office "));

        assertThat(saved.code()).isEqualTo("Test");
        assertThat(saved.name()).isEqualTo("Fictional Office");
        assertThat(saved.active()).isTrue();
        verify(departmentRepository).existsByCode("Test");
        verify(audit).recordCurrentActor("DEPARTMENT", id, "CREATED", null,
                Map.of("code", "Test", "name", "Fictional Office", "active", true, "version", 0L));
    }

    @Test
    void duplicateDepartmentCodeIsRejectedBeforeWritingOrAuditing() {
        when(departmentRepository.existsByCode("TEST")).thenReturn(true);

        assertThatThrownBy(() -> departments.create(department("TEST", "Fictional Office")))
                .isInstanceOf(MasterDataConflictException.class).hasMessageContaining("already uses this code");
        verify(departmentRepository).existsByCode("TEST");
        verifyNoInteractions(audit);
    }

    @Test
    void concurrentDuplicateFailurePropagatesBeforeAnyAuditIsRecorded() {
        when(departmentRepository.saveAndFlush(any(Department.class)))
                .thenThrow(new DataIntegrityViolationException("unique constraint"));

        assertThatThrownBy(() -> departments.create(department("TEST", "Fictional Office")))
                .isInstanceOf(DataIntegrityViolationException.class);
        verifyNoInteractions(audit);
    }

    @Test
    void staleDepartmentAndPositionEditsLeaveExistingValuesUntouched() {
        UUID departmentId = UUID.randomUUID();
        Department existingDepartment = new Department("TEST", "Current Office");
        ReflectionTestUtils.setField(existingDepartment, "version", 2L);
        when(departmentRepository.findById(departmentId)).thenReturn(Optional.of(existingDepartment));
        DepartmentForm department = department("OLD", "Stale Office");
        department.setVersion(1L);

        UUID positionId = UUID.randomUUID();
        Position existingPosition = new Position("Current Officer");
        ReflectionTestUtils.setField(existingPosition, "version", 3L);
        when(positionRepository.findById(positionId)).thenReturn(Optional.of(existingPosition));
        PositionForm position = position("Stale Officer");
        position.setVersion(2L);

        assertThatThrownBy(() -> departments.update(departmentId, department))
                .isInstanceOf(MasterDataConflictException.class);
        assertThatThrownBy(() -> positions.update(positionId, position))
                .isInstanceOf(MasterDataConflictException.class);
        assertThat(existingDepartment.getCode()).isEqualTo("TEST");
        assertThat(existingDepartment.getName()).isEqualTo("Current Office");
        assertThat(existingPosition.getTitle()).isEqualTo("Current Officer");
        verifyNoInteractions(audit);
    }

    @Test
    void deactivationPreservesIdentityAndAuditsBothStates() {
        UUID id = UUID.randomUUID();
        Department existing = new Department("TEST", "Fictional Office");
        ReflectionTestUtils.setField(existing, "id", id);
        when(departmentRepository.findById(id)).thenReturn(Optional.of(existing));
        DepartmentForm form = department("TEST", "Fictional Office");
        form.setVersion(0L);
        form.setActive(false);

        var saved = departments.update(id, form);

        assertThat(saved.id()).isEqualTo(id);
        assertThat(saved.active()).isFalse();
        verify(departmentRepository).saveAndFlush(existing);
        verify(audit).recordCurrentActor("DEPARTMENT", id, "DEACTIVATED",
                Map.of("code", "TEST", "name", "Fictional Office", "active", true, "version", 0L),
                Map.of("code", "TEST", "name", "Fictional Office", "active", false, "version", 0L));
    }

    @Test
    void positionTitlesMayBeDuplicated() {
        when(positionRepository.saveAndFlush(any(Position.class))).thenAnswer(invocation -> {
            Position saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
            return saved;
        });

        var first = positions.create(position(" Fictional Officer "));
        var second = positions.create(position("Fictional Officer"));

        assertThat(first.title()).isEqualTo(second.title()).isEqualTo("Fictional Officer");
        assertThat(first.id()).isNotEqualTo(second.id());
    }

    @Test
    void listsIncludeInactiveRecordsAsDetachedViewData() {
        Department inactive = new Department("TEST", "Fictional Office");
        inactive.revise("TEST", "Fictional Office", false);
        when(departmentRepository.findAllByOrderByNameAscCodeAsc()).thenReturn(List.of(inactive));
        when(positionRepository.findAllByOrderByTitleAscIdAsc()).thenReturn(List.of(new Position("Fictional Officer")));

        assertThat(departments.list()).singleElement().satisfies(item -> assertThat(item.active()).isFalse());
        assertThat(positions.list()).singleElement().satisfies(item -> assertThat(item.title()).isEqualTo("Fictional Officer"));
    }

    private static DepartmentForm department(String code, String name) {
        DepartmentForm form = new DepartmentForm();
        form.setCode(code);
        form.setName(name);
        return form;
    }

    private static PositionForm position(String title) {
        PositionForm form = new PositionForm();
        form.setTitle(title);
        return form;
    }

    private static void authenticate(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "fictional-admin", "unused", AuthorityUtils.createAuthorityList("ROLE_" + role)));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    @Import({DepartmentService.class, PositionService.class})
    static class TestConfiguration {

        @Bean
        static MethodValidationPostProcessor methodValidation() {
            return new MethodValidationPostProcessor();
        }
    }
}
