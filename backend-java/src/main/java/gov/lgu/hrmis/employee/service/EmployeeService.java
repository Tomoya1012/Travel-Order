package gov.lgu.hrmis.employee.service;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.employee.dto.AssignmentOption;
import gov.lgu.hrmis.employee.dto.EmployeeForm;
import gov.lgu.hrmis.employee.dto.EmployeeView;
import gov.lgu.hrmis.employee.entity.Employee;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.organization.FormValidation;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import gov.lgu.hrmis.organization.department.Department;
import gov.lgu.hrmis.organization.department.DepartmentRepository;
import gov.lgu.hrmis.organization.position.Position;
import gov.lgu.hrmis.organization.position.PositionRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@PreAuthorize("@employeeAccess.canMaintain(authentication)")
@Transactional(readOnly = true)
public class EmployeeService {
    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final PositionRepository positions;
    private final AuditService audit;

    public EmployeeService(EmployeeRepository employees, DepartmentRepository departments,
            PositionRepository positions, AuditService audit) {
        this.employees = employees;
        this.departments = departments;
        this.positions = positions;
        this.audit = audit;
    }

    public List<EmployeeView> list() {
        return employees.findAllByOrderByLastNameAscFirstNameAscEmployeeNoAsc().stream().map(EmployeeView::from).toList();
    }

    public EmployeeView get(@NotNull UUID id) { return EmployeeView.from(find(id)); }

    public List<AssignmentOption> departmentOptions(UUID employeeId) {
        UUID current = employeeId == null ? null : find(employeeId).getDepartment().getId();
        return departments.findAllByOrderByNameAscCodeAsc().stream()
                .filter(value -> value.isActive() || value.getId().equals(current))
                .map(value -> new AssignmentOption(value.getId(), value.getCode() + " - " + value.getName(), value.isActive()))
                .toList();
    }

    public List<AssignmentOption> positionOptions(UUID employeeId) {
        UUID current = employeeId == null ? null : find(employeeId).getPosition().getId();
        return positions.findAllByOrderByTitleAscIdAsc().stream()
                .filter(value -> value.isActive() || value.getId().equals(current))
                .map(value -> new AssignmentOption(value.getId(), value.getTitle(), value.isActive())).toList();
    }

    @Transactional
    public EmployeeView create(@NotNull @Valid EmployeeForm form) {
        if (employees.existsByEmployeeNo(form.getEmployeeNo())) { throw duplicateNumber(); }
        Department department = resolveDepartment(form.getDepartmentId(), null);
        Position position = resolvePosition(form.getPositionId(), null);
        Employee employee = new Employee(form.getEmployeeNo(), department, position, form.getLastName(),
                form.getFirstName(), form.getMiddleName(), form.getSuffix(), form.getSalary(),
                form.getEmploymentStatus(), form.getDateHired());
        revise(employee, form, department, position);
        employees.saveAndFlush(employee);
        audit.recordCurrentActor("EMPLOYEE", employee.getId(), "CREATED", null, snapshot(employee));
        return EmployeeView.from(employee);
    }

    @Transactional
    @Validated(FormValidation.Update.class)
    public EmployeeView update(@NotNull UUID id, @NotNull @Valid EmployeeForm form) {
        Employee employee = find(id);
        if (form.getVersion() == null || employee.getVersion() != form.getVersion()) {
            throw new MasterDataConflictException("This employee was changed by another user. Reload the saved version before editing.");
        }
        if (employees.existsByEmployeeNoAndIdNot(form.getEmployeeNo(), id)) { throw duplicateNumber(); }
        Department department = resolveDepartment(form.getDepartmentId(), employee.getDepartment().getId());
        Position position = resolvePosition(form.getPositionId(), employee.getPosition().getId());
        Map<String, Object> before = snapshot(employee);
        boolean wasActive = employee.isActive();
        revise(employee, form, department, position);
        employees.saveAndFlush(employee);
        String action = wasActive == employee.isActive() ? "UPDATED" : employee.isActive() ? "REACTIVATED" : "DEACTIVATED";
        audit.recordCurrentActor("EMPLOYEE", id, action, before, snapshot(employee));
        return EmployeeView.from(employee);
    }

    private Employee find(UUID id) {
        return employees.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Employee not found."));
    }

    private Department resolveDepartment(UUID id, UUID existingId) {
        Department value = departments.findForEmployeeAssignment(id)
                .orElseThrow(() -> new EmployeeValidationException("Select an existing department."));
        if (!value.isActive() && !value.getId().equals(existingId)) {
            throw new EmployeeValidationException("Select an active department. Existing inactive assignments may be retained.");
        }
        return value;
    }

    private Position resolvePosition(UUID id, UUID existingId) {
        Position value = positions.findForEmployeeAssignment(id)
                .orElseThrow(() -> new EmployeeValidationException("Select an existing position."));
        if (!value.isActive() && !value.getId().equals(existingId)) {
            throw new EmployeeValidationException("Select an active position. Existing inactive assignments may be retained.");
        }
        return value;
    }

    private MasterDataConflictException duplicateNumber() {
        return new MasterDataConflictException("An employee already uses this employee number. Enter a different number.");
    }

    private void revise(Employee employee, EmployeeForm form, Department department, Position position) {
        employee.revise(form.getEmployeeNo(), department, position, form.getLastName(), form.getFirstName(),
                form.getMiddleName(), form.getSuffix(), form.getSalary(), form.getEmploymentStatus(),
                form.getDateHired(), form.isActive());
    }

    private Map<String, Object> snapshot(Employee value) {
        // Nulls are deliberate: audit history distinguishes absent optional data from populated data.
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("employeeNo", value.getEmployeeNo());
        data.put("departmentId", value.getDepartment().getId());
        data.put("positionId", value.getPosition().getId());
        data.put("lastName", value.getLastName());
        data.put("firstName", value.getFirstName());
        data.put("middleName", value.getMiddleName());
        data.put("suffix", value.getSuffix());
        data.put("salary", value.getSalary());
        data.put("employmentStatus", value.getEmploymentStatus());
        data.put("dateHired", value.getDateHired() == null ? null : value.getDateHired().toString());
        data.put("active", value.isActive());
        data.put("version", value.getVersion());
        return data;
    }
}
