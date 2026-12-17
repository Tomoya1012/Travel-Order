package gov.lgu.hrmis.work.schedule;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface WorkScheduleDayRepository extends JpaRepository<WorkScheduleDay,UUID> {
    List<WorkScheduleDay> findAllByScheduleIdOrderByDayOfWeekAsc(UUID scheduleId);
}
