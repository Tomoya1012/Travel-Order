package gov.lgu.hrmis.work.calculation;
import gov.lgu.hrmis.work.calendar.CalendarDayView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
public record WorkRangeFacts(LocalDate startDate,LocalDate endDate,long totalCalendarDays,BigDecimal totalScheduledWorkHours,
        List<WorkDateFacts> perDateBreakdown,List<CalendarDayView> calendarContext,java.util.Map<LocalDate,java.util.UUID> scheduleContext,List<String> warnings) {}
