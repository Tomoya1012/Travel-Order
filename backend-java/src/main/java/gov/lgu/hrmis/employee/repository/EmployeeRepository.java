package gov.lgu.hrmis.employee.repository;

import gov.lgu.hrmis.employee.entity.Employee;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

public interface EmployeeRepository extends JpaRepository<Employee, UUID> {

    @EntityGraph(attributePaths = {"department", "position"})
    List<Employee> findAllByOrderByLastNameAscFirstNameAscEmployeeNoAsc();

    boolean existsByEmployeeNo(String employeeNo);

    boolean existsByEmployeeNoAndIdNot(String employeeNo, UUID id);

    Optional<Employee> findByEmployeeNo(String employeeNo);

    List<Employee> findAllByDepartment_IdAndActiveTrueOrderByLastNameAscFirstNameAsc(UUID departmentId);
}
