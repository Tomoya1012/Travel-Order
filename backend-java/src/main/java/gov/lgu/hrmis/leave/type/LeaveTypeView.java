package gov.lgu.hrmis.leave.type;
import java.util.UUID;
public record LeaveTypeView(UUID id, String code, String name, String description, boolean active, boolean creditBased, long version) {
    public boolean employeeWorkflow(){return active&&creditBased&&java.util.Set.of("VL","SL").contains(code);}
    public static LeaveTypeView from(LeaveType value) { return new LeaveTypeView(value.getId(),value.getCode(),value.getName(),value.getDescription(),value.isActive(),value.isCreditBased(),value.getVersion()); }
}
