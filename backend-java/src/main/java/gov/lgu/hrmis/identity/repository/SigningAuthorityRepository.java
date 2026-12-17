package gov.lgu.hrmis.identity.repository;

import gov.lgu.hrmis.identity.entity.AuthorityType;
import gov.lgu.hrmis.identity.entity.SigningAuthority;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SigningAuthorityRepository extends JpaRepository<SigningAuthority, UUID> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from SigningAuthority a where a.id=:id")
    java.util.Optional<SigningAuthority> lockById(UUID id);

    List<SigningAuthority> findAllByUser_Id(UUID userId);

    /**
     * Finds candidates for one exact department scope (null means an unscoped authority).
     * Callers still need to enforce roles, account status, ownership, and workflow state.
     */
    @Query("""
            select authority from SigningAuthority authority
            where authority.authorityType = :authorityType
              and authority.active = true
              and authority.effectiveFrom <= :asOf
              and (authority.effectiveTo is null or authority.effectiveTo >= :asOf)
              and ((:departmentId is null and authority.department is null)
                or authority.department.id = :departmentId)
            order by authority.effectiveFrom desc, authority.id
            """)
    List<SigningAuthority> findActiveByTypeAndDepartment(
            @Param("authorityType") AuthorityType authorityType,
            @Param("departmentId") UUID departmentId,
            @Param("asOf") LocalDate asOf);
}
