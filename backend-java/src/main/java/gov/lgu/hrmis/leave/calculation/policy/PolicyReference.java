package gov.lgu.hrmis.leave.calculation.policy;
import java.time.LocalDate;
public record PolicyReference(String policyId,String version,LocalDate effectiveFrom,String rule,String sourceUrl) {}
