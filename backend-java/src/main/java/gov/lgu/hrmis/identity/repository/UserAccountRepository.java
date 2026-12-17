package gov.lgu.hrmis.identity.repository;

import gov.lgu.hrmis.identity.entity.UserAccount;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    java.util.List<UserAccount> findAllByOrderByUsernameAsc();

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    boolean existsByEmployee_Id(UUID employeeId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from UserAccount account where account.id in :ids order by account.id")
    java.util.List<UserAccount> lockForAccountOperation(@Param("ids") java.util.Collection<UUID> ids);

    Optional<UserAccount> findByUsername(String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from UserAccount account where account.username = :username")
    Optional<UserAccount> findByUsernameForAuthentication(@Param("username") String username);

    Optional<UserAccount> findByEmail(String email);

    Optional<UserAccount> findByEmployee_Id(UUID employeeId);
}
