package gov.lgu.hrmis.leave.calculation;
import gov.lgu.hrmis.leave.calculation.policy.PolicyReference;
import java.math.BigDecimal;
import java.util.List;
public record AccrualCalculation(boolean complete,BigDecimal vacationEarned,BigDecimal sickEarned,
        VerifiedServiceFacts serviceFacts,PolicyReference policy,List<String> warnings) {}
