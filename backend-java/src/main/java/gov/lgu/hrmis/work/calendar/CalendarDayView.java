package gov.lgu.hrmis.work.calendar;
import java.time.LocalDate;
import java.util.UUID;
public record CalendarDayView(UUID id,LocalDate date,String name,CalendarDayType type,CalendarScope scope,boolean active,LocalDate announcedOn,String sourceReference,String remarks,long version) {
    public static CalendarDayView from(OfficialCalendarDay d) { return new CalendarDayView(d.getId(),d.getDate(),d.getName(),d.getType(),d.getScope(),d.isActive(),d.getAnnouncedOn(),d.getSourceReference(),d.getRemarks(),d.getVersion()); }
}
