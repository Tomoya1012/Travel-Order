package gov.lgu.hrmis.leave.calculation;

import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.calculation.policy.*;
import gov.lgu.hrmis.work.calculation.*;
import gov.lgu.hrmis.work.schedule.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.stereotype.Component;
import static gov.lgu.hrmis.leave.calculation.policy.CscWorkRules.*;

@Component
public class CscDeductionCalculator {
    private final CscPolicyRegistry policies;
    public CscDeductionCalculator(CscPolicyRegistry policies) { this.policies=policies; }
    public LeaveDateRangeCalculation calculate(String version,WorkRangeFacts facts,Map<LocalDate,PartialDay> partials,DeductionContext context) {
        if(facts==null||partials==null||context==null) throw new FoundationValidationException("Supply date facts, partial-day details and applicability confirmations.");
        var policy=policies.resolve(version,facts.startDate());
        for(var entry:partials.entrySet()) {
            if(entry.getKey()==null||entry.getValue()==null||entry.getKey().isBefore(facts.startDate())||entry.getKey().isAfter(facts.endDate())) {
                throw new FoundationValidationException("Partial-day details must belong to the requested date range.");
            }
        }
        List<String> warnings=new ArrayList<>(facts.warnings());
        if(!context.standardVlSlEligibility()) warnings.add("Confirm ordinary VL/SL eligibility; other leave regimes need a separate rule.");
        if(!context.ordinaryCalendarTreatmentConfirmed()) warnings.add("Confirm ordinary holiday treatment; essential 24/7 staffing and partial work suspensions need additional facts.");
        if(!context.calendarVerified()) warnings.add("HR must verify calendar coverage for the range and surrounding compressed-workweek dates.");
        List<LeaveDateCalculation> result=new ArrayList<>();
        BigDecimal total=CreditPrecision.ZERO;long effectiveTotal=0;boolean complete=warnings.isEmpty();
        for(var date:facts.perDateBreakdown()) {
            var schedule=date.schedule();
            var rules=new ArrayList<PolicyReference>();rules.add(policy.reference("SECTION_27_TABLE_IV"));
            String reason=date.reason();
            Integer effective=date.scheduledMinutes();Integer requested=null;BigDecimal units=null;
            String unresolved=null;
            if(schedule!=null) {
                if(schedule.kind()==ScheduleKind.UNCONFIRMED) unresolved="Schedule has no confirmed calculation policy.";
                var day=schedule.days().stream().filter(d->d.dayOfWeek()==date.date().getDayOfWeek().getValue()).findFirst();
                if(day.isPresent()&&day.get().startTime()!=null&&day.get().endTime().isBefore(day.get().startTime())) unresolved="Overnight holiday allocation needs an approved rule.";
                if(schedule.kind()==ScheduleKind.COMPRESSED_FOUR_DAY) {
                    rules.add(compressed("V_B_2_6"));
                    if(date.date().isBefore(COMPRESSED_EFFECTIVE_FROM)) unresolved="This compressed policy is not supported before 2026-03-06.";
                    var monday=date.date().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                    var friday=monday.plusDays(4);
                    var offDayEvents=facts.calendarContext().stream().filter(e->!e.date().isBefore(monday)&&!e.date().isAfter(friday))
                        .filter(e->schedule.days().stream().noneMatch(d->d.dayOfWeek()==e.date().getDayOfWeek().getValue())).toList();
                    if(!offDayEvents.isEmpty()) {
                        rules.add(compressed("V_B_2_3_AND_2_5"));
                        if(offDayEvents.stream().anyMatch(e->e.announcedOn()==null||!e.announcedOn().isBefore(monday))) {
                            unresolved="Holiday on compressed day off: declaration timing or already-rendered work needs HR confirmation; no retroactive recomputation assumed.";
                        } else if(monday.datesUntil(friday.plusDays(1))
                                .anyMatch(d->!Objects.equals(facts.scheduleContext().get(d),schedule.id()))) {
                            unresolved="A schedule change overlaps the holiday/day-off rule; HR must confirm the applicable weekly schedule.";
                        } else if(effective!=null&&effective>0) {
                            effective=STANDARD_DAY_MINUTES;
                            reason+=" Eight-hour reversion: pre-announced holiday on the designated compressed day off.";
                        }
                    }
                }
            }
            if(effective!=null) effectiveTotal+=effective;
            if(schedule==null) unresolved="No applicable schedule.";
            if(unresolved==null) {
                requested=effective;
                if(partials.containsKey(date.date())) requested=partials.get(date.date()).requestedMinutes(effective);
                if(date.classification()!=WorkDateClassification.WORKING_DAY) {
                    units=CreditPrecision.ZERO;
                    rules.add(policy.reference("SECTION_1_AND_SECTION_33"));
                    if(schedule.kind()==ScheduleKind.COMPRESSED_FOUR_DAY && date.scheduledMinutes()>0
                            && !date.calendarEntries().isEmpty()) rules.add(compressed("V_B_2_4"));
                    reason+=" No charge for this configured non-working date under the confirmed ordinary-calendar context.";
                } else {
                    units=policy.timeUnits(requested);
                    reason+=" Charge based on "+requested+" working minutes; whole hours plus printed remainder-minute table value.";
                }
            } else {
                complete=false;warnings.add(date.date()+": "+unresolved);reason+=" "+unresolved;
            }
            if(units!=null) total=total.add(units);
            result.add(new LeaveDateCalculation(date.date(),schedule==null?null:schedule.id(),schedule==null?"Unassigned":schedule.code()+" - "+schedule.name(),
                schedule==null?0:schedule.version(),schedule==null?null:schedule.approvalReference(),date.scheduledMinutes(),effective,requested,date.classification(),units,reason,List.copyOf(rules)));
        }
        return new LeaveDateRangeCalculation(facts.startDate(),facts.endDate(),facts.totalCalendarDays(),facts.totalScheduledWorkHours(),
            CreditPrecision.hours(effectiveTotal),complete?CreditPrecision.exact(total):null,complete,List.copyOf(result),List.copyOf(warnings),policy.reference("SECTION_27_TABLE_IV"));
    }
}
