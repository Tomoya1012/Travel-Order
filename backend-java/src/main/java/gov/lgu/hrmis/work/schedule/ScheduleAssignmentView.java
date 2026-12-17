package gov.lgu.hrmis.work.schedule;
import java.time.LocalDate;
import java.util.UUID;
public record ScheduleAssignmentView(UUID id,UUID employeeId,String employeeLabel,UUID scheduleId,String scheduleLabel,LocalDate effectiveFrom,LocalDate effectiveTo,boolean active,long version) {}
