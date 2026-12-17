package gov.lgu.hrmis.work.schedule;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.employee.dto.AssignmentOption;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.security.FoundationActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service @Validated @Transactional(readOnly=true)
@PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class ScheduleAssignmentService {
    private final ScheduleAssignmentRepository assignments;
    private final WorkScheduleRepository schedules;
    private final WorkScheduleService scheduleService;
    private final EmployeeRepository employees;
    private final FoundationActor actor;
    private final AuditService audit;
    public ScheduleAssignmentService(ScheduleAssignmentRepository assignments,WorkScheduleRepository schedules,
            WorkScheduleService scheduleService,EmployeeRepository employees,FoundationActor actor,AuditService audit) {
        this.assignments=assignments;this.schedules=schedules;this.scheduleService=scheduleService;this.employees=employees;this.actor=actor;this.audit=audit;
    }
    public List<ScheduleAssignmentView> list() { return assignments.findAllByOrderByEffectiveFromDesc().stream().map(this::view).toList(); }
    public ScheduleAssignmentView get(@NotNull UUID id) {
        return view(assignments.findById(id).orElseThrow(()->new MasterDataNotFoundException("Assignment not found.")));
    }
    public List<AssignmentOption> employees() {
        return employees.findAllByOrderByLastNameAscFirstNameAscEmployeeNoAsc().stream()
            .map(e->new AssignmentOption(e.getId(),e.getEmployeeNo()+" - "+e.getLastName()+", "+e.getFirstName(),e.isActive())).toList();
    }
    @Transactional
    public UUID save(UUID id,@NotNull @Valid ScheduleAssignmentForm form) {
        UUID creator=actor.requireAny(RoleCode.SYSTEM_ADMIN,RoleCode.HR);
        if(form.getEffectiveTo()!=null&&form.getEffectiveTo().isBefore(form.getEffectiveFrom())) throw new FoundationValidationException("End date precedes start date.");
        var employee=employees.findById(form.getEmployeeId()).orElseThrow(()->new FoundationValidationException("Employee not found."));
        var schedule=schedules.lockById(form.getScheduleId()).orElseThrow(()->new FoundationValidationException("Schedule not found."));
        var assignment=id==null?new EmployeeScheduleAssignment(form,creator):
            assignments.lockById(id).orElseThrow(()->new MasterDataNotFoundException("Assignment not found."));
        var before=id==null?null:snapshot(assignment);
        if(id==null) {
            if(!employee.isActive()||!schedule.isActive()) throw new FoundationValidationException("New assignments require an active employee and schedule.");
        } else {
            if(form.getVersion()==null||form.getVersion()!=assignment.getVersion()) throw new MasterDataConflictException("Assignment changed. Reload before saving.");
            if(!assignment.getEmployeeId().equals(form.getEmployeeId())||!assignment.getScheduleId().equals(form.getScheduleId())
                    ||!assignment.getEffectiveFrom().equals(form.getEffectiveFrom())) {
                throw new FoundationValidationException("Keep the original employee, schedule and start date. End-date and create a new assignment.");
            }
            boolean extendsPeriod=assignment.getEffectiveTo()!=null
                && (form.getEffectiveTo()==null||form.getEffectiveTo().isAfter(assignment.getEffectiveTo()));
            if(form.isActive() && (!assignment.isActive()||extendsPeriod) && (!employee.isActive()||!schedule.isActive())) {
                throw new FoundationValidationException("Extending or reactivating an assignment requires an active employee and schedule.");
            }
            assignment.end(form.getEffectiveTo(),form.isActive());
        }
        assignments.saveAndFlush(assignment);
        audit.record(creator,"EMPLOYEE_SCHEDULE",assignment.getId(),id==null?"CREATED":"UPDATED",before,snapshot(assignment));
        return assignment.getId();
    }
    /** Inactive schedule definitions remain resolvable for already assigned historical periods. */
    public Optional<ScheduleView> resolve(@NotNull UUID employeeId,@NotNull LocalDate date) {
        var candidates=assignments.effective(employeeId,date);
        if(candidates.size()>1) throw new MasterDataConflictException("Ambiguous employee schedule.");
        return candidates.stream().findFirst().map(a->scheduleService.get(a.getScheduleId()));
    }
    private ScheduleAssignmentView view(EmployeeScheduleAssignment a) {
        var e=employees.findById(a.getEmployeeId()).orElseThrow();var s=schedules.findById(a.getScheduleId()).orElseThrow();
        return new ScheduleAssignmentView(a.getId(),e.getId(),e.getEmployeeNo()+" - "+e.getLastName()+", "+e.getFirstName(),s.getId(),s.getCode()+" - "+s.getName(),
            a.getEffectiveFrom(),a.getEffectiveTo(),a.isActive(),a.getVersion());
    }
    private Map<String,Object> snapshot(EmployeeScheduleAssignment a) {
        var m=new LinkedHashMap<String,Object>();m.put("employeeId",a.getEmployeeId());m.put("scheduleId",a.getScheduleId());m.put("from",a.getEffectiveFrom().toString());
        m.put("through",Objects.toString(a.getEffectiveTo(),null));m.put("active",a.isActive());m.put("version",a.getVersion());return m;
    }
}
