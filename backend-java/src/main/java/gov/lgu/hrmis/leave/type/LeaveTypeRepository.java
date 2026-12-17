package gov.lgu.hrmis.leave.type;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
public interface LeaveTypeRepository extends JpaRepository<LeaveType, UUID> {
    List<LeaveType> findAllByOrderByCodeAsc();
    Optional<LeaveType> findByCode(String code);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from LeaveType t where t.id=:id")
    Optional<LeaveType> lockById(UUID id);
}
