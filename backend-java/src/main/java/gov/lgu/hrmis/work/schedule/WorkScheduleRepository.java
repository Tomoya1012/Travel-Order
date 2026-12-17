package gov.lgu.hrmis.work.schedule;
import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
public interface WorkScheduleRepository extends JpaRepository<WorkSchedule,UUID> {
    List<WorkSchedule> findAllByOrderByCodeAsc();
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select s from WorkSchedule s where s.id=:id")
    Optional<WorkSchedule> lockById(UUID id);
}
