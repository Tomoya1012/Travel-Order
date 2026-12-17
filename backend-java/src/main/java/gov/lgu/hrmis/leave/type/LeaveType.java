package gov.lgu.hrmis.leave.type;
import gov.lgu.hrmis.common.persistence.AuditedEntity;
import jakarta.persistence.*;
@Entity @Table(name="leave_types")
public class LeaveType extends AuditedEntity {
    @Column(nullable=false, unique=true, length=30) private String code;
    @Column(nullable=false, length=150) private String name;
    @Column(length=1000) private String description;
    @Column(nullable=false) private boolean active = true;
    @Column(name="credit_based", nullable=false) private boolean creditBased = true;
    @Version private long version;
    protected LeaveType() {}
    public LeaveType(LeaveTypeForm form) { revise(form); }
    public void revise(LeaveTypeForm form) { code=form.getCode(); name=form.getName(); description=form.getDescription(); active=form.isActive(); creditBased=form.isCreditBased(); }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public boolean isActive() { return active; }
    public boolean isCreditBased() { return creditBased; }
    public long getVersion() { return version; }
}
