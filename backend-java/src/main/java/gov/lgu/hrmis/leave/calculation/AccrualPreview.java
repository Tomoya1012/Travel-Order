package gov.lgu.hrmis.leave.calculation;
import gov.lgu.hrmis.work.calculation.WorkRangeFacts;
import java.math.BigDecimal;
import java.util.*;
public record AccrualPreview(UUID employeeId,String employeeLabel,BalanceSnapshot vacationBalance,BalanceSnapshot sickBalance,
        AccrualCalculation calculation,BigDecimal projectedVacation,BigDecimal projectedSick,WorkRangeFacts scheduleFacts,List<String> warnings) {}
