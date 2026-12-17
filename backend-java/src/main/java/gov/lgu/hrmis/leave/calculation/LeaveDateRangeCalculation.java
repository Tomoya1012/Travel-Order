package gov.lgu.hrmis.leave.calculation;
import gov.lgu.hrmis.leave.calculation.policy.PolicyReference;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
public record LeaveDateRangeCalculation(LocalDate startDate,LocalDate endDate,long totalCalendarDays,BigDecimal totalScheduledWorkHours,
        BigDecimal effectiveScheduledWorkHours,BigDecimal chargeableUnits,boolean complete,List<LeaveDateCalculation> perDateBreakdown,
        List<String> warnings,PolicyReference policy) {}
