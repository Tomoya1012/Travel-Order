package gov.lgu.hrmis.leave.calculation;

import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.calculation.policy.*;
import gov.lgu.hrmis.work.calculation.WorkingTimeCalculator;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class CscAccrualCalculator {
    private final CscPolicyRegistry policies;
    public CscAccrualCalculator(CscPolicyRegistry policies) { this.policies=policies; }
    public AccrualCalculation calculate(String version,VerifiedServiceFacts facts) {
        if(facts==null) throw new FoundationValidationException("Supply service facts.");
        WorkingTimeCalculator.validateRange(facts.startDate(),facts.endDate());
        var policy=policies.resolve(version,facts.startDate());
        List<String> warnings=new ArrayList<>();
        if(!facts.verified()||facts.sourceReference()==null||facts.sourceReference().isBlank()) warnings.add("HR must verify authoritative service facts and provide their reference.");
        if(!facts.standardVlSlEligibility()) warnings.add("Confirm ordinary VL/SL eligibility; special-law, part-time and other entitlement regimes are not inferred.");
        if(facts.basis()==null) warnings.add("Select the applicable service computation basis.");
        if(!warnings.isEmpty()) return new AccrualCalculation(false,null,null,facts,policy.reference("SECTION_27"),List.copyOf(warnings));
        BigDecimal earned;String rule;
        switch(facts.basis()) {
            case QUALIFYING_FULL_MONTHS -> {
                requireFullMonths(facts);
                if(facts.qualifyingMonths()==null||ChronoUnit.MONTHS.between(YearMonth.from(facts.startDate()),YearMonth.from(facts.endDate()))+1!=facts.qualifyingMonths()) {
                    throw new FoundationValidationException("Full-month quantity must match the complete supplied period.");
                }
                if(facts.serviceDays()!=null||facts.daysPresent()!=null||facts.lwopDays()!=null) throw new FoundationValidationException("Supply only full-month facts for Table I.");
                earned=policy.monthly(facts.qualifyingMonths());rule="SECTION_27_TABLE_I";
            }
            case VERIFIED_DAILY_SERVICE -> {
                if(!YearMonth.from(facts.startDate()).equals(YearMonth.from(facts.endDate()))||facts.serviceDays()==null
                        ||facts.serviceDays()>ChronoUnit.DAYS.between(facts.startDate(),facts.endDate())+1) {
                    throw new FoundationValidationException("Daily service needs a single-month period and a verified day count within that period.");
                }
                if(facts.qualifyingMonths()!=null||facts.daysPresent()!=null||facts.lwopDays()!=null) throw new FoundationValidationException("Supply only daily-service facts for Table II.");
                earned=policy.daily(facts.serviceDays());rule="SECTION_27_TABLE_II";
            }
            case TABLE_III_LWOP_NO_VL -> {
                requireFullMonths(facts);
                if(!YearMonth.from(facts.startDate()).equals(YearMonth.from(facts.endDate()))) throw new FoundationValidationException("Table III covers one month at a time.");
                if(!facts.tableIIIApplicable()) return new AccrualCalculation(false,null,null,facts,policy.reference("SECTION_27_TABLE_III"),
                    List.of("HR must confirm Table III applicability, including no remaining VL, and its verified 30-day present/LWOP quantities."));
                if(facts.qualifyingMonths()!=null||facts.serviceDays()!=null) throw new FoundationValidationException("Supply only Table III present/LWOP facts.");
                earned=policy.tableIII(facts.daysPresent(),facts.lwopDays());rule="SECTION_27_TABLE_III";
            }
            default -> throw new FoundationValidationException("Unsupported service basis.");
        }
        return new AccrualCalculation(true,earned,earned,facts,policy.reference(rule),List.copyOf(warnings));
    }
    private void requireFullMonths(VerifiedServiceFacts f) {
        if(f.startDate().getDayOfMonth()!=1||!f.endDate().equals(YearMonth.from(f.endDate()).atEndOfMonth())) {
            throw new FoundationValidationException("Use complete calendar-month boundaries for this computation basis.");
        }
    }
}
