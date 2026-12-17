package gov.lgu.hrmis.work.schedule;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.security.FoundationActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import static gov.lgu.hrmis.leave.calculation.policy.CscWorkRules.*;

@Service @Validated @Transactional(readOnly=true)
@PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class WorkScheduleService {
    private final WorkScheduleRepository schedules;
    private final WorkScheduleDayRepository days;
    private final ScheduleAssignmentRepository assignments;
    private final FoundationActor actor;
    private final AuditService audit;
    public WorkScheduleService(WorkScheduleRepository schedules,WorkScheduleDayRepository days,
            ScheduleAssignmentRepository assignments,FoundationActor actor,AuditService audit) {
        this.schedules=schedules;this.days=days;this.assignments=assignments;this.actor=actor;this.audit=audit;
    }
    public List<ScheduleView> list() { return schedules.findAllByOrderByCodeAsc().stream().map(this::view).toList(); }
    public ScheduleView get(@NotNull UUID id) {
        return view(schedules.findById(id).orElseThrow(()->new MasterDataNotFoundException("Schedule not found.")));
    }
    @Transactional
    public UUID save(UUID id,@NotNull @Valid ScheduleForm form) {
        UUID creator=actor.requireAny(RoleCode.SYSTEM_ADMIN,RoleCode.HR);
        validate(form);
        var schedule=id==null?new WorkSchedule(form,creator):schedules.lockById(id).orElseThrow(()->new MasterDataNotFoundException("Schedule not found."));
        var before=id==null?null:snapshot(view(schedule));
        boolean assigned=id!=null&&assignments.existsByScheduleId(id);
        if(id!=null && (form.getVersion()==null||form.getVersion()!=schedule.getVersion())) {
            throw new MasterDataConflictException("Schedule changed. Reload before saving.");
        }
        if(assigned) {
            var current=view(schedule);
            var proposed=form.getDays().stream().filter(d->d.getWorkingMinutes()>0)
                .map(d->new ScheduleView.Day(d.getDayOfWeek(),d.getWorkingMinutes(),d.getStartTime(),d.getEndTime()))
                .sorted(Comparator.comparingInt(ScheduleView.Day::dayOfWeek)).toList();
            if(!Objects.equals(current.code(),form.getCode())||!Objects.equals(current.name(),form.getName())
                    ||!Objects.equals(current.description(),form.getDescription())||current.kind()!=form.getKind()
                    ||!Objects.equals(current.approvalReference(),form.getApprovalReference())||!current.days().equals(proposed)) {
                throw new FoundationValidationException("An assigned schedule is historical. Create a new schedule and end-date/reassign the employee.");
            }
            schedule.setActive(form.isActive());
        } else {
            schedule.revise(form);
        }
        schedules.saveAndFlush(schedule);
        if(!assigned) {
            days.deleteAll(days.findAllByScheduleIdOrderByDayOfWeekAsc(schedule.getId()));
            days.flush();
            for(var day:form.getDays()) if(day.getWorkingMinutes()>0) days.save(new WorkScheduleDay(schedule.getId(),day));
            days.flush();
        }
        audit.record(creator,"WORK_SCHEDULE",schedule.getId(),id==null?"CREATED":"UPDATED",before,snapshot(view(schedule)));
        return schedule.getId();
    }
    private void validate(ScheduleForm form) {
        if(form.getKind()!=ScheduleKind.UNCONFIRMED && (form.getApprovalReference()==null||form.getApprovalReference().isBlank())) {
            throw new FoundationValidationException("Record the approved schedule reference before enabling a calculation policy.");
        }
        var distinct=new HashSet<Integer>();
        int workingDays=0,total=0;
        for(var day:form.getDays()) {
            if(!distinct.add(day.getDayOfWeek())) throw new FoundationValidationException("A weekday can appear only once.");
            int minutes=day.getWorkingMinutes();
            if(minutes>0) { workingDays++;total+=minutes; }
            if((day.getStartTime()==null)!=(day.getEndTime()==null)) throw new FoundationValidationException("Supply both expected start/end times or neither.");
            if(day.getStartTime()!=null) {
                long span=Duration.between(day.getStartTime(),day.getEndTime()).toMinutes();
                if(span<0) span+=1440;
                if(span==0||minutes==0||minutes>span||day.getStartTime().getSecond()!=0||day.getEndTime().getSecond()!=0) {
                    throw new FoundationValidationException("Expected times must contain the working duration at whole-minute precision.");
                }
            }
            if(form.getKind()==ScheduleKind.STANDARD_OR_FLEXIBLE && minutes>STANDARD_DAY_MINUTES) {
                throw new FoundationValidationException("Use an approved compressed schedule or an unconfirmed schedule for workdays longer than eight hours.");
            }
            if(form.getKind()==ScheduleKind.COMPRESSED_FOUR_DAY && minutes>0 && (minutes!=COMPRESSED_DAY_MINUTES||day.getDayOfWeek()>5)) {
                throw new FoundationValidationException("This compressed policy requires four weekday workdays of ten working hours.");
            }
        }
        if(workingDays==0) throw new FoundationValidationException("Configure at least one working day.");
        if(form.getKind()==ScheduleKind.COMPRESSED_FOUR_DAY && (workingDays!=4||total!=COMPRESSED_WEEK_MINUTES)) {
            throw new FoundationValidationException("This compressed policy requires exactly four ten-hour weekday workdays.");
        }
    }
    private ScheduleView view(WorkSchedule s) {
        return new ScheduleView(s.getId(),s.getCode(),s.getName(),s.getDescription(),s.getKind(),s.getApprovalReference(),s.isActive(),s.getVersion(),
            assignments.existsByScheduleId(s.getId()),days.findAllByScheduleIdOrderByDayOfWeekAsc(s.getId()).stream()
                .map(d->new ScheduleView.Day(d.getDayOfWeek(),d.getWorkingMinutes(),d.getStartTime(),d.getEndTime())).toList());
    }
    private Map<String,Object> snapshot(ScheduleView s) {
        var m=new LinkedHashMap<String,Object>();m.put("code",s.code());m.put("name",s.name());m.put("description",s.description());m.put("kind",s.kind().name());
        m.put("approvalReference",s.approvalReference());m.put("active",s.active());m.put("version",s.version());
        m.put("days",s.days().stream().map(d->Map.of("day",d.dayOfWeek(),"minutes",d.workingMinutes(),
            "start",Objects.toString(d.startTime(),""),"end",Objects.toString(d.endTime(),""))).toList());return m;
    }
}
