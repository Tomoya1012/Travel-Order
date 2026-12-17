package gov.lgu.hrmis.leave.calculation;
import java.math.BigDecimal;
import java.time.LocalDate;
/** HR-supplied authoritative service quantities, never inferred from attendance or calendar facts. */
public record VerifiedServiceFacts(LocalDate startDate,LocalDate endDate,ServiceBasis basis,Integer qualifyingMonths,
        Integer serviceDays,BigDecimal daysPresent,BigDecimal lwopDays,boolean verified,boolean standardVlSlEligibility,
        boolean tableIIIApplicable,String sourceReference) {}
