package gov.lgu.hrmis.work.calculation;
import gov.lgu.hrmis.work.schedule.ScheduleView;
import gov.lgu.hrmis.work.calendar.CalendarDayView;
import java.time.LocalDate;
import java.util.List;
public record WorkDateFacts(LocalDate date,ScheduleView schedule,Integer scheduledMinutes,WorkDateClassification classification,List<CalendarDayView> calendarEntries,String reason) {}
