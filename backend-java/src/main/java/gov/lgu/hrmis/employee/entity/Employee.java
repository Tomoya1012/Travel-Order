package gov.lgu.hrmis.employee.entity;

import gov.lgu.hrmis.common.persistence.AuditedEntity;
import gov.lgu.hrmis.organization.department.Department;
import gov.lgu.hrmis.organization.position.Position;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

@Entity
@Table(name = "employees")
public class Employee extends AuditedEntity {

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "employee_no", nullable = false, unique = true, length = 50)
    private String employeeNo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id", nullable = false)
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "position_id", nullable = false)
    private Position position;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "middle_name", length = 100)
    private String middleName;

    @Column(length = 20)
    private String suffix;

    @Column(precision = 14, scale = 2)
    private BigDecimal salary;

    @Column(name = "employment_status", length = 50)
    private String employmentStatus;

    @Column(name = "date_hired")
    private LocalDate dateHired;

    @Column(nullable = false)
    private boolean active = true;

    protected Employee() {
    }

    public Employee(String employeeNo, Department department, Position position,
            String lastName, String firstName, String middleName, String suffix,
            BigDecimal salary, String employmentStatus, LocalDate dateHired) {
        this.employeeNo = Objects.requireNonNull(employeeNo, "employeeNo");
        this.department = Objects.requireNonNull(department, "department");
        this.position = Objects.requireNonNull(position, "position");
        this.lastName = Objects.requireNonNull(lastName, "lastName");
        this.firstName = Objects.requireNonNull(firstName, "firstName");
        this.middleName = middleName;
        this.suffix = suffix;
        this.salary = salary;
        this.employmentStatus = employmentStatus;
        this.dateHired = dateHired;
    }

    public String getEmployeeNo() {
        return employeeNo;
    }

    public Department getDepartment() {
        return department;
    }

    public Position getPosition() {
        return position;
    }

    public String getLastName() {
        return lastName;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getMiddleName() {
        return middleName;
    }

    public String getSuffix() {
        return suffix;
    }

    public BigDecimal getSalary() {
        return salary;
    }

    public String getEmploymentStatus() {
        return employmentStatus;
    }

    public LocalDate getDateHired() {
        return dateHired;
    }

    public boolean isActive() {
        return active;
    }

    public long getVersion() {
        return version;
    }

    public void revise(String employeeNo, Department department, Position position,
            String lastName, String firstName, String middleName, String suffix,
            BigDecimal salary, String employmentStatus, LocalDate dateHired, boolean active) {
        this.employeeNo = Objects.requireNonNull(employeeNo, "employeeNo");
        this.department = Objects.requireNonNull(department, "department");
        this.position = Objects.requireNonNull(position, "position");
        this.lastName = Objects.requireNonNull(lastName, "lastName");
        this.firstName = Objects.requireNonNull(firstName, "firstName");
        this.middleName = middleName;
        this.suffix = suffix;
        this.salary = salary;
        this.employmentStatus = employmentStatus;
        this.dateHired = dateHired;
        this.active = active;
    }
}
