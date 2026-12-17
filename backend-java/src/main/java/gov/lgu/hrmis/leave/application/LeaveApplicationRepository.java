package gov.lgu.hrmis.leave.application;
import java.util.*; import jakarta.persistence.LockModeType; import org.springframework.data.jpa.repository.*;
public interface LeaveApplicationRepository extends JpaRepository<LeaveApplication,UUID> {
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from LeaveApplication a where a.id=:id")
 Optional<LeaveApplication> lockById(UUID id);
 List<LeaveApplication> findAllByEmployeeIdOrderByCreatedAtDescIdDesc(UUID employeeId);
 Optional<LeaveApplication> findByIdAndEmployeeId(UUID id,UUID employeeId);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from LeaveApplication a where a.id=:id and a.employeeId=:employeeId")
 Optional<LeaveApplication> lockOwned(UUID id,UUID employeeId);
}
