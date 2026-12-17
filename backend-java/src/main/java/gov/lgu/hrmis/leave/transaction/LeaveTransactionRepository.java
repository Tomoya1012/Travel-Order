package gov.lgu.hrmis.leave.transaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.data.jpa.repository.*;
public interface LeaveTransactionRepository extends JpaRepository<LeaveTransaction, UUID> {
    List<LeaveTransaction> findAllByLeaveAccountIdOrderByEffectiveDateAscCreatedAtAscIdAsc(UUID accountId);
    Optional<LeaveTransaction> findByLeaveAccountIdAndSourceAndReference(UUID accountId,String source,String reference);
    @Query(value="select coalesce(sum(case when transaction_type in ('DEDUCTION','ADJUSTMENT_DEBIT') then -amount else amount end),0) from leave_transactions where leave_account_id=:accountId and effective_date<=:asOf", nativeQuery=true)
    BigDecimal balance(UUID accountId, LocalDate asOf);
}
