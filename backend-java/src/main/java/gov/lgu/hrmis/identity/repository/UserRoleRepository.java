package gov.lgu.hrmis.identity.repository;

import gov.lgu.hrmis.identity.entity.UserRole;
import gov.lgu.hrmis.identity.entity.UserRoleId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRoleRepository extends JpaRepository<UserRole, UserRoleId> {

    List<UserRole> findAllByUser_Id(UUID userId);
}
