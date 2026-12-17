package gov.lgu.hrmis.leave.calculation.policy;
import java.math.BigDecimal;
public interface CscLeavePolicy {
    String version();
    BigDecimal monthly(int qualifyingMonths);
    BigDecimal daily(int verifiedServiceDays);
    BigDecimal tableIII(BigDecimal verifiedDaysPresent,BigDecimal verifiedLwopDays);
    BigDecimal timeUnits(int workingMinutes);
    PolicyReference reference(String rule);
}
