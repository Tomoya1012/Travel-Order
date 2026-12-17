package gov.lgu.hrmis.work.schedule;
import gov.lgu.hrmis.common.persistence.AuditedEntity;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.UUID;
@Entity @Table(name="employee_schedule_assignments")
public class EmployeeScheduleAssignment extends AuditedEntity {
    @Column(name="employee_id",nullable=false,updatable=false) private UUID employeeId;
    @Column(name="schedule_id",nullable=false,updatable=false) private UUID scheduleId;
    @Column(name="effective_from",nullable=false,updatable=false) private LocalDate effectiveFrom;
    @Column(name="effective_to") private LocalDate effectiveTo;
    @Column(nullable=false) private boolean active=true;
    @Version private long version;
    @Column(name="created_by",nullable=false,updatable=false) private UUID createdBy;
    protected EmployeeScheduleAssignment() {}
    public EmployeeScheduleAssignment(ScheduleAssignmentForm f,UUID creator) { employeeId=f.getEmployeeId();scheduleId=f.getScheduleId();effectiveFrom=f.getEffectiveFrom();effectiveTo=f.getEffectiveTo();active=f.isActive();createdBy=creator; }
    public void end(LocalDate date,boolean active) { effectiveTo=date;this.active=active; }
    public UUID getEmployeeId() { return employeeId; }
    public UUID getScheduleId() { return scheduleId; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }
}
