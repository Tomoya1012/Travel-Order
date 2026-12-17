package gov.lgu.hrmis.work.schedule;
import java.time.LocalTime;
import java.util.*;
public record ScheduleView(UUID id,String code,String name,String description,ScheduleKind kind,String approvalReference,boolean active,long version,boolean assigned,List<Day> days) {
    public record Day(int dayOfWeek,int workingMinutes,LocalTime startTime,LocalTime endTime) {}
}
