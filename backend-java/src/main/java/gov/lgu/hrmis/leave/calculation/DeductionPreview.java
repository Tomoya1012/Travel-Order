package gov.lgu.hrmis.leave.calculation;
import java.math.BigDecimal;
import java.util.*;
public record DeductionPreview(UUID employeeId,String employeeLabel,String leaveType,BalanceSnapshot balance,
        LeaveDateRangeCalculation calculation,BigDecimal projectedBalance,List<String> warnings) {}
