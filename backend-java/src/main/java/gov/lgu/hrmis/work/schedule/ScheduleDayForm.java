package gov.lgu.hrmis.work.schedule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
public class ScheduleDayForm {
    @Min(1) @Max(7) private int dayOfWeek;
    @Min(0) @Max(1440) private int workingMinutes;
    @DateTimeFormat(iso=DateTimeFormat.ISO.TIME) private LocalTime startTime;
    @DateTimeFormat(iso=DateTimeFormat.ISO.TIME) private LocalTime endTime;
    public int getDayOfWeek() { return dayOfWeek; }
    public void setDayOfWeek(int value) { dayOfWeek=value; }
    public int getWorkingMinutes() { return workingMinutes; }
    public void setWorkingMinutes(int value) { workingMinutes=value; }
    public LocalTime getStartTime() { return startTime; }
    public void setStartTime(LocalTime value) { startTime=value; }
    public LocalTime getEndTime() { return endTime; }
    public void setEndTime(LocalTime value) { endTime=value; }

}
