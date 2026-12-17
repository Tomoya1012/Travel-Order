package gov.lgu.hrmis.identity.entity;

import gov.lgu.hrmis.common.persistence.UuidEntity;
import gov.lgu.hrmis.organization.department.Department;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

@Entity
@Table(name = "signing_authorities")
public class SigningAuthority extends UuidEntity {

    @jakarta.persistence.Version
    private long version;

    public long getVersion() { return version; }

    public void revise(AuthorityType type, UserAccount user, Department department, LocalDate from, LocalDate to, boolean active) {
        this.authorityType = type; this.user = user; this.department = department;
        this.effectiveFrom = from; this.effectiveTo = to; this.active = active;
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "authority_type", nullable = false, length = 30)
    private AuthorityType authorityType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserAccount user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SigningAuthority() {
    }

    public SigningAuthority(AuthorityType authorityType, UserAccount user, Department department,
            LocalDate effectiveFrom, LocalDate effectiveTo) {
        this.authorityType = Objects.requireNonNull(authorityType, "authorityType");
        this.user = Objects.requireNonNull(user, "user");
        this.department = department;
        this.effectiveFrom = Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        this.effectiveTo = effectiveTo;
    }

    @PrePersist
    protected void initializeCreatedAt() {
        createdAt = Instant.now();
    }

    public AuthorityType getAuthorityType() {
        return authorityType;
    }

    public UserAccount getUser() {
        return user;
    }

    public Department getDepartment() {
        return department;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
