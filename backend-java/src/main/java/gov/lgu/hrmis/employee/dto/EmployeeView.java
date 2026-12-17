package gov.lgu.hrmis.employee.dto;

import gov.lgu.hrmis.employee.entity.Employee;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record EmployeeView(UUID id, String employeeNo, UUID departmentId, String departmentName,
        UUID positionId, String positionTitle, String lastName, String firstName, String middleName,
        String suffix, BigDecimal salary, String employmentStatus, LocalDate dateHired,
        boolean active, long version) {
    public static EmployeeView from(Employee employee) {
        return new EmployeeView(employee.getId(), employee.getEmployeeNo(), employee.getDepartment().getId(),
                employee.getDepartment().getName(), employee.getPosition().getId(), employee.getPosition().getTitle(),
                employee.getLastName(), employee.getFirstName(), employee.getMiddleName(), employee.getSuffix(),
                employee.getSalary(), employee.getEmploymentStatus(), employee.getDateHired(),
                employee.isActive(), employee.getVersion());
    }
}
