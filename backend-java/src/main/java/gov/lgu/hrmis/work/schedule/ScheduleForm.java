package gov.lgu.hrmis.work.schedule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
public class ScheduleForm {
    @NotBlank @Size(max=50) private String code;
    @NotBlank @Size(max=150) private String name;
    @Size(max=1000) private String description;
    @NotNull private ScheduleKind kind = ScheduleKind.UNCONFIRMED;
    @Size(max=200) private String approvalReference;
     private boolean active = true;
    @PositiveOrZero private Long version;
    @NotNull @Size(min=1,max=7) private List<@NotNull @Valid ScheduleDayForm> days = new ArrayList<>();
    public String getCode() { return code; }
    public void setCode(String value) { code=value==null?null:value.strip(); }
    public String getName() { return name; }
    public void setName(String value) { name=value==null?null:value.strip(); }
    public String getDescription() { return description; }
    public void setDescription(String value) { description=value==null?null:value.strip(); }
    public ScheduleKind getKind() { return kind; }
    public void setKind(ScheduleKind value) { kind=value; }
    public String getApprovalReference() { return approvalReference; }
    public void setApprovalReference(String value) { approvalReference=value==null?null:value.strip(); }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { active=value; }
    public Long getVersion() { return version; }
    public void setVersion(Long value) { version=value; }
    public List<@NotNull @Valid ScheduleDayForm> getDays() { return days; }
    public void setDays(List<@NotNull @Valid ScheduleDayForm> value) { days=value; }
    public ScheduleForm() { for(int d=1;d<=7;d++) { var row=new ScheduleDayForm();row.setDayOfWeek(d);days.add(row); } }
}
