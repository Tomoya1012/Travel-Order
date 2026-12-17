package gov.lgu.hrmis.leave.account;
import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
public interface LeaveAccountRepository extends JpaRepository<LeaveAccount,UUID> {
    Optional<LeaveAccount> findByEmployeeIdAndLeaveTypeId(UUID employeeId, UUID leaveTypeId);
    boolean existsByLeaveTypeId(UUID leaveTypeId);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from LeaveAccount a where a.id=:id")
    Optional<LeaveAccount> lockById(UUID id);
    // A posting updates the guard, so SERIALIZABLE callers cannot reuse a pre-posting snapshot.
    @Query(value="select a.id from leave_accounts a join leave_account_posting_guards g on g.leave_account_id=a.id where a.id=:id for update of a,g",nativeQuery=true)
    Optional<UUID> lockForPosting(UUID id);
}
