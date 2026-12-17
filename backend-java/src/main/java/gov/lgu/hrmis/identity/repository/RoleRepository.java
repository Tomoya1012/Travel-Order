package gov.lgu.hrmis.identity.repository;

import gov.lgu.hrmis.identity.entity.Role;
import gov.lgu.hrmis.identity.entity.RoleCode;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByCode(RoleCode code);
}
