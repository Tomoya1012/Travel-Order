package gov.lgu.hrmis.work.calendar;
import gov.lgu.hrmis.common.persistence.AuditedEntity;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.UUID;
@Entity @Table(name="official_calendar_days")
public class OfficialCalendarDay extends AuditedEntity {
    @Column(name="calendar_date",nullable=false) private LocalDate date;
    @Column(nullable=false,length=200) private String name;
    @Enumerated(EnumType.STRING) @Column(name="day_type",nullable=false,length=30) private CalendarDayType type;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private CalendarScope scope;
    @Column(nullable=false) private boolean active;
    @Column(name="announced_on") private LocalDate announcedOn;
    @Column(name="source_reference",nullable=false,length=200) private String sourceReference;
    @Column(length=1000) private String remarks;
    @Version private long version;
    @Column(name="created_by",nullable=false,updatable=false) private UUID createdBy;
    protected OfficialCalendarDay() {}
    public OfficialCalendarDay(CalendarDayForm form,UUID creator) { revise(form);createdBy=creator; }
    public void revise(CalendarDayForm f) { date=f.getDate();name=f.getName();type=f.getType();scope=f.getScope();active=f.isActive();announcedOn=f.getAnnouncedOn();sourceReference=f.getSourceReference();remarks=f.getRemarks(); }
    public LocalDate getDate() { return date; }
    public String getName() { return name; }
    public CalendarDayType getType() { return type; }
    public CalendarScope getScope() { return scope; }
    public boolean isActive() { return active; }
    public LocalDate getAnnouncedOn() { return announcedOn; }
    public String getSourceReference() { return sourceReference; }
    public String getRemarks() { return remarks; }
    public long getVersion() { return version; }
}
