package gov.lgu.hrmis.leave.application;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Early feedback only; V17 enforces the same rule under an employee-wide guard. */
@Component
class LeaveAbsenceConflicts {
    static final String MESSAGE="Requested dates conflict with finalized leave. Review the dates with HR; same-date partial requests cannot be combined.";
    private final JdbcTemplate jdbc;
    LeaveAbsenceConflicts(JdbcTemplate jdbc){this.jdbc=jdbc;}
    boolean exists(UUID employee,UUID application,LocalDate start,LocalDate end){
        return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM leave_applications WHERE employee_id=? AND id<>? AND status='FINALIZED' AND start_date<=? AND end_date>=?)",
                Boolean.class,employee,application,end,start);
    }
}
