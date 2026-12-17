package gov.lgu.hrmis.work.schedule;
import gov.lgu.hrmis.common.persistence.UuidEntity;
import jakarta.persistence.*;
import java.time.LocalTime;
import java.util.UUID;
@Entity @Table(name="work_schedule_days")
public class WorkScheduleDay extends UuidEntity {
    @Column(name="schedule_id",nullable=false) private UUID scheduleId;
    @Column(name="day_of_week",nullable=false) private int dayOfWeek;
    @Column(name="working_minutes",nullable=false) private int workingMinutes;
    @Column(name="start_time") private LocalTime startTime;
    @Column(name="end_time") private LocalTime endTime;
    protected WorkScheduleDay() {}
    public WorkScheduleDay(UUID scheduleId,ScheduleDayForm day) {
        this.scheduleId=scheduleId;dayOfWeek=day.getDayOfWeek();workingMinutes=day.getWorkingMinutes();startTime=day.getStartTime();endTime=day.getEndTime();
    }
    public int getDayOfWeek() { return dayOfWeek; }
    public int getWorkingMinutes() { return workingMinutes; }
    public LocalTime getStartTime() { return startTime; }
    public LocalTime getEndTime() { return endTime; }
}
