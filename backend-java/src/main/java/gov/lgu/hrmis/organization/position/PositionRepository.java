package gov.lgu.hrmis.organization.position;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface PositionRepository extends JpaRepository<Position, UUID> {

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select record from Position record where record.id = :id")
    java.util.Optional<Position> findForEmployeeAssignment(@Param("id") UUID id);

    List<Position> findAllByOrderByTitleAscIdAsc();

    List<Position> findAllByActiveTrueOrderByTitleAsc();
}
