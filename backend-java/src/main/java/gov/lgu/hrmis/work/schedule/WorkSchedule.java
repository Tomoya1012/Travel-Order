package gov.lgu.hrmis.work.schedule;
import gov.lgu.hrmis.common.persistence.AuditedEntity;
import jakarta.persistence.*;
import java.util.UUID;
@Entity @Table(name="work_schedules")
public class WorkSchedule extends AuditedEntity {
    @Column(nullable=false,length=50) private String code;
    @Column(nullable=false,length=150) private String name;
    @Column(length=1000) private String description;
    @Enumerated(EnumType.STRING) @Column(name="schedule_kind",nullable=false,length=30) private ScheduleKind kind;
    @Column(name="approval_reference",length=200) private String approvalReference;
    @Column(nullable=false) private boolean active;
    @Version private long version;
    @Column(name="created_by",nullable=false,updatable=false) private UUID createdBy;
    protected WorkSchedule() {}
    public WorkSchedule(ScheduleForm form,UUID creator) { revise(form);createdBy=creator; }
    public void revise(ScheduleForm f) { code=f.getCode();name=f.getName();description=f.getDescription();kind=f.getKind();approvalReference=f.getApprovalReference();active=f.isActive(); }
    public void setActive(boolean value) { active=value; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public ScheduleKind getKind() { return kind; }
    public String getApprovalReference() { return approvalReference; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }
}
