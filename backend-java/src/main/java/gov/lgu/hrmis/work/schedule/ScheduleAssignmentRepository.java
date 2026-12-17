package gov.lgu.hrmis.work.schedule;
import java.time.LocalDate;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
public interface ScheduleAssignmentRepository extends JpaRepository<EmployeeScheduleAssignment,UUID> {
    boolean existsByScheduleId(UUID scheduleId);
    List<EmployeeScheduleAssignment> findAllByOrderByEffectiveFromDesc();
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from EmployeeScheduleAssignment a where a.id=:id")
    Optional<EmployeeScheduleAssignment> lockById(UUID id);
    @Query("select a from EmployeeScheduleAssignment a where a.employeeId=:employeeId and a.active=true and a.effectiveFrom<=:date and (a.effectiveTo is null or a.effectiveTo>=:date)")
    List<EmployeeScheduleAssignment> effective(UUID employeeId,LocalDate date);
}
