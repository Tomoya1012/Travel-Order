package gov.lgu.hrmis.work.calendar;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
public class CalendarDayForm {
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate date;
    @NotBlank @Size(max=200) private String name;
    @NotNull private CalendarDayType type;
    @NotNull private CalendarScope scope = CalendarScope.LGU;
     private boolean active = true;
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate announcedOn;
    @NotBlank @Size(max=200) private String sourceReference;
    @Size(max=1000) private String remarks;
    @PositiveOrZero private Long version;
    public LocalDate getDate() { return date; }
    public void setDate(LocalDate value) { date=value; }
    public String getName() { return name; }
    public void setName(String value) { name=value==null?null:value.strip(); }
    public CalendarDayType getType() { return type; }
    public void setType(CalendarDayType value) { type=value; }
    public CalendarScope getScope() { return scope; }
    public void setScope(CalendarScope value) { scope=value; }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { active=value; }
    public LocalDate getAnnouncedOn() { return announcedOn; }
    public void setAnnouncedOn(LocalDate value) { announcedOn=value; }
    public String getSourceReference() { return sourceReference; }
    public void setSourceReference(String value) { sourceReference=value==null?null:value.strip(); }
    public String getRemarks() { return remarks; }
    public void setRemarks(String value) { remarks=value==null?null:value.strip(); }
    public Long getVersion() { return version; }
    public void setVersion(Long value) { version=value; }

}
