package gov.lgu.hrmis.organization.department;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface DepartmentRepository extends JpaRepository<Department, UUID> {

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select record from Department record where record.id = :id")
    java.util.Optional<Department> findForEmployeeAssignment(@Param("id") UUID id);

    Optional<Department> findByCode(String code);

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);

    List<Department> findAllByOrderByNameAscCodeAsc();

    List<Department> findAllByActiveTrueOrderByNameAsc();
}
