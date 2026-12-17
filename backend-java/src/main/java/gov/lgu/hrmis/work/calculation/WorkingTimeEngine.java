package gov.lgu.hrmis.work.calculation;

import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import gov.lgu.hrmis.work.calendar.*;
import gov.lgu.hrmis.work.schedule.*;
import java.math.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
@PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN') or @leaveOwner.isOwn(#employeeId)")
public class WorkingTimeEngine {
    private final ScheduleAssignmentRepository assignments;
    private final WorkScheduleRepository schedules;
    private final WorkScheduleDayRepository days;
    private final OfficialCalendarRepository calendar;
    private final EmployeeRepository employees;
    public WorkingTimeEngine(ScheduleAssignmentRepository assignments,WorkScheduleRepository schedules,WorkScheduleDayRepository days,
            OfficialCalendarRepository calendar,EmployeeRepository employees) {
        this.assignments=assignments;this.schedules=schedules;this.days=days;this.calendar=calendar;this.employees=employees;
    }
    private Optional<ScheduleView> resolve(UUID employeeId,LocalDate date) {
        var found=assignments.effective(employeeId,date);
        if(found.size()>1) throw new gov.lgu.hrmis.organization.MasterDataConflictException("Ambiguous employee schedule.");
        return found.stream().findFirst().map(a->{
            var s=schedules.findById(a.getScheduleId()).orElseThrow();
            return new ScheduleView(s.getId(),s.getCode(),s.getName(),s.getDescription(),s.getKind(),s.getApprovalReference(),s.isActive(),s.getVersion(),true,
                days.findAllByScheduleIdOrderByDayOfWeekAsc(s.getId()).stream().map(d->new ScheduleView.Day(d.getDayOfWeek(),d.getWorkingMinutes(),d.getStartTime(),d.getEndTime())).toList());
        });
    }
    public WorkRangeFacts calculate(UUID employeeId,LocalDate start,LocalDate end) {
        validateRange(start,end);
        if(employeeId==null||!employees.existsById(employeeId)) throw new MasterDataNotFoundException("Employee not found.");
        var contextStart=start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var contextEnd=end.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        var context=calendar.findAllByActiveTrueAndDateBetweenOrderByDateAscScopeAsc(contextStart,contextEnd).stream().map(CalendarDayView::from).toList();
        var scheduleByDate=new LinkedHashMap<LocalDate,ScheduleView>();
        var scheduleContext=new LinkedHashMap<LocalDate,UUID>();
        for(LocalDate day=contextStart;!day.isAfter(contextEnd);day=day.plusDays(1)) {
            var found=resolve(employeeId,day);
            if(found.isPresent()) { scheduleByDate.put(day,found.get());scheduleContext.put(day,found.get().id()); }
        }
        List<WorkDateFacts> dates=new ArrayList<>();List<String> warnings=new ArrayList<>();
        long minutes=0;
        for(LocalDate date=start;!date.isAfter(end);date=date.plusDays(1)) {
            final LocalDate current=date;
            var events=context.stream().filter(e->e.date().equals(current)).toList();
            var schedule=Optional.ofNullable(scheduleByDate.get(date));
            if(schedule.isEmpty()) {
                warnings.add("No effective schedule on "+date+".");
                dates.add(new WorkDateFacts(date,null,null,WorkDateClassification.MISSING_SCHEDULE,events,"Schedule must be assigned; no workday assumption made."));
                continue;
            }
            var definition=schedule.get();
            var day=definition.days().stream().filter(d->d.dayOfWeek()==current.getDayOfWeek().getValue()).findFirst();
            int duration=day.map(ScheduleView.Day::workingMinutes).orElse(0);minutes+=duration;
            WorkDateClassification classification;
            String reason;
            if(!events.isEmpty()) {
                classification=events.stream().anyMatch(e->e.type()!=CalendarDayType.OTHER_NON_WORKING_DAY)?WorkDateClassification.HOLIDAY:WorkDateClassification.OTHER_NON_WORKING;
                reason=events.stream().map(e->e.name()+" ["+e.scope()+": "+e.sourceReference()+"]").collect(java.util.stream.Collectors.joining("; "));
                if(duration==0) reason+="; also not scheduled for work.";
            } else if(duration==0) { classification=WorkDateClassification.NOT_SCHEDULED;reason="No working duration in the effective schedule for this weekday."; }
            else { classification=WorkDateClassification.WORKING_DAY;reason="Scheduled working duration before CSC policy and partial-day evaluation."; }
            dates.add(new WorkDateFacts(date,definition,duration,classification,events,reason));
        }
        // Hours are explanatory; whole minutes remain the authoritative duration facts.
        return new WorkRangeFacts(start,end,ChronoUnit.DAYS.between(start,end)+1,
            gov.lgu.hrmis.leave.calculation.policy.CreditPrecision.hours(minutes),
            List.copyOf(dates),List.copyOf(context),Map.copyOf(scheduleContext),List.copyOf(warnings));
    }
    public static void validateRange(LocalDate start,LocalDate end) {
        if(start==null||end==null||end.isBefore(start)) throw new FoundationValidationException("Enter an inclusive date range with end on or after start.");
        if(ChronoUnit.DAYS.between(start,end)>=366) throw new FoundationValidationException("Limit each preview to 366 calendar days.");
    }
}

