package gov.lgu.hrmis.leave.calculation;
import gov.lgu.hrmis.leave.calculation.policy.PolicyReference;
import gov.lgu.hrmis.work.calculation.WorkDateClassification;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
public record LeaveDateCalculation(LocalDate date,UUID scheduleId,String schedule,long scheduleVersion,String approvalReference,
        Integer scheduledMinutes,Integer effectiveMinutes,Integer requestedMinutes,WorkDateClassification classification,
        BigDecimal chargeableUnits,String reason,List<PolicyReference> rules) {}
