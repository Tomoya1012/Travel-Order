package gov.lgu.hrmis.work.calendar;
import java.time.LocalDate;
import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
public interface OfficialCalendarRepository extends JpaRepository<OfficialCalendarDay,UUID> {
    List<OfficialCalendarDay> findAllByOrderByDateDescScopeAsc();
    List<OfficialCalendarDay> findAllByActiveTrueAndDateBetweenOrderByDateAscScopeAsc(LocalDate start,LocalDate end);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select c from OfficialCalendarDay c where c.id=:id")
    Optional<OfficialCalendarDay> lockById(UUID id);
}
