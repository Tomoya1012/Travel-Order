package gov.lgu.hrmis.work.calculation;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
/** Existing administrative facade. Employee intake uses the ownership-scoped shared engine. */
@Service @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
@PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class WorkingTimeCalculator {
    private final WorkingTimeEngine engine;
    public WorkingTimeCalculator(WorkingTimeEngine engine) { this.engine=engine; }
    public WorkRangeFacts calculate(UUID employeeId,LocalDate start,LocalDate end) { return engine.calculate(employeeId,start,end); }
    public static void validateRange(LocalDate start,LocalDate end) { WorkingTimeEngine.validateRange(start,end); }
}
