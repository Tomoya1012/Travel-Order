package gov.lgu.hrmis.organization.department;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.organization.FormValidation;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@PreAuthorize("hasRole('SYSTEM_ADMIN')")
@Transactional(readOnly = true)
public class DepartmentService {

    private final DepartmentRepository departments;
    private final AuditService audit;

    public DepartmentService(DepartmentRepository departments, AuditService audit) {
        this.departments = departments;
        this.audit = audit;
    }

    public List<DepartmentView> list() {
        return departments.findAllByOrderByNameAscCodeAsc().stream().map(DepartmentView::from).toList();
    }

    public DepartmentView get(@NotNull UUID id) {
        return DepartmentView.from(find(id));
    }

    @Transactional
    public DepartmentView create(@NotNull @Valid DepartmentForm form) {
        if (departments.existsByCode(form.getCode())) {
            throw duplicateCode();
        }
        Department department = new Department(form.getCode(), form.getName());
        department.revise(form.getCode(), form.getName(), form.isActive());
        departments.saveAndFlush(department);
        audit.recordCurrentActor("DEPARTMENT", department.getId(), "CREATED", null, snapshot(department));
        return DepartmentView.from(department);
    }

    @Transactional
    @Validated(FormValidation.Update.class)
    public DepartmentView update(@NotNull UUID id, @NotNull @Valid DepartmentForm form) {
        Department department = find(id);
        if (form.getVersion() == null || department.getVersion() != form.getVersion()) {
            throw new MasterDataConflictException("This department was changed by another administrator. Reload it before saving.");
        }
        if (departments.existsByCodeAndIdNot(form.getCode(), id)) {
            throw duplicateCode();
        }
        Map<String, Object> before = snapshot(department);
        boolean wasActive = department.isActive();
        department.revise(form.getCode(), form.getName(), form.isActive());
        departments.saveAndFlush(department);
        String action = wasActive == department.isActive() ? "UPDATED"
                : department.isActive() ? "REACTIVATED" : "DEACTIVATED";
        audit.recordCurrentActor("DEPARTMENT", id, action, before, snapshot(department));
        return DepartmentView.from(department);
    }

    private Department find(UUID id) {
        return departments.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Department not found."));
    }

    private MasterDataConflictException duplicateCode() {
        return new MasterDataConflictException("A department already uses this code. Enter a different code.");
    }

    private Map<String, Object> snapshot(Department department) {
        return Map.of("code", department.getCode(), "name", department.getName(),
                "active", department.isActive(), "version", department.getVersion());
    }
}
