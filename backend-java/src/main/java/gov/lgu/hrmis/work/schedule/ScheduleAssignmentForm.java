package gov.lgu.hrmis.work.schedule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
public class ScheduleAssignmentForm {
    @NotNull private UUID employeeId;
    @NotNull private UUID scheduleId;
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate effectiveFrom;
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate effectiveTo;
     private boolean active = true;
    @PositiveOrZero private Long version;
    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID value) { employeeId=value; }
    public UUID getScheduleId() { return scheduleId; }
    public void setScheduleId(UUID value) { scheduleId=value; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate value) { effectiveFrom=value; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate value) { effectiveTo=value; }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { active=value; }
    public Long getVersion() { return version; }
    public void setVersion(Long value) { version=value; }

}
