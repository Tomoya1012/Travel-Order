package gov.lgu.hrmis.employee.dto;

import gov.lgu.hrmis.organization.FormValidation;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;

public class EmployeeForm {

    @NotBlank(message = "Enter an employee number.")
    @Size(max = 50)
    private String employeeNo;

    @NotNull(message = "Select a department.")
    private UUID departmentId;

    @NotNull(message = "Select a position.")
    private UUID positionId;

    @NotBlank(message = "Enter a last name.")
    @Size(max = 100)
    private String lastName;

    @NotBlank(message = "Enter a first name.")
    @Size(max = 100)
    private String firstName;

    @Size(max = 100)
    private String middleName;

    @Size(max = 20)
    private String suffix;

    @DecimalMin(value = "0.00", message = "Salary cannot be negative.")
    @Digits(integer = 12, fraction = 2, message = "Salary must have at most 12 whole digits and 2 decimal places.")
    private BigDecimal salary;

    @Size(max = 50)
    private String employmentStatus;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate dateHired;

    private boolean active = true;

    @NotNull(groups = FormValidation.Update.class, message = "Reload this record before saving.")
    @PositiveOrZero(message = "Reload this record before saving.")
    private Long version;

    public static EmployeeForm from(EmployeeView employee) {
        EmployeeForm form = new EmployeeForm();
        form.employeeNo = employee.employeeNo();
        form.departmentId = employee.departmentId();
        form.positionId = employee.positionId();
        form.lastName = employee.lastName();
        form.firstName = employee.firstName();
        form.middleName = employee.middleName();
        form.suffix = employee.suffix();
        form.salary = employee.salary();
        form.employmentStatus = employee.employmentStatus();
        form.dateHired = employee.dateHired();
        form.active = employee.active();
        form.version = employee.version();
        return form;
    }

    public String getEmployeeNo() { return employeeNo; }

    public void setEmployeeNo(String employeeNo) { this.employeeNo = employeeNo == null ? null : employeeNo.strip(); }

    public UUID getDepartmentId() { return departmentId; }

    public void setDepartmentId(UUID departmentId) { this.departmentId = departmentId; }

    public UUID getPositionId() { return positionId; }

    public void setPositionId(UUID positionId) { this.positionId = positionId; }

    public String getLastName() { return lastName; }

    public void setLastName(String lastName) { this.lastName = lastName == null ? null : lastName.strip(); }

    public String getFirstName() { return firstName; }

    public void setFirstName(String firstName) { this.firstName = firstName == null ? null : firstName.strip(); }

    public String getMiddleName() { return middleName; }

    public void setMiddleName(String middleName) { this.middleName = middleName == null || middleName.isBlank() ? null : middleName.strip(); }

    public String getSuffix() { return suffix; }

    public void setSuffix(String suffix) { this.suffix = suffix == null || suffix.isBlank() ? null : suffix.strip(); }

    public BigDecimal getSalary() { return salary; }

    public void setSalary(BigDecimal salary) { this.salary = salary; }

    public String getEmploymentStatus() { return employmentStatus; }

    public void setEmploymentStatus(String employmentStatus) { this.employmentStatus = employmentStatus == null || employmentStatus.isBlank() ? null : employmentStatus.strip(); }

    public LocalDate getDateHired() { return dateHired; }

    public void setDateHired(LocalDate dateHired) { this.dateHired = dateHired; }

    public boolean isActive() { return active; }

    public void setActive(boolean active) { this.active = active; }

    public Long getVersion() { return version; }

    public void setVersion(Long version) { this.version = version; }
}

