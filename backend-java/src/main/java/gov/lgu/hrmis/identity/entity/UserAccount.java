package gov.lgu.hrmis.identity.entity;

import gov.lgu.hrmis.common.persistence.AuditedEntity;
import gov.lgu.hrmis.employee.entity.Employee;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "user_accounts")
public class UserAccount extends AuditedEntity {

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", unique = true)
    private Employee employee;

    @Column(nullable = false, unique = true, length = 100)
    private String username;

    @Column(unique = true, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "account_locked", nullable = false)
    private boolean accountLocked;

    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "password_changed_at", nullable = false)
    private Instant passwordChangedAt;

    @Column(name = "credentials_version", nullable = false)
    private long credentialsVersion;

    @Column(name = "password_change_required", nullable = false)
    private boolean passwordChangeRequired;

    protected UserAccount() {
    }

    /**
     * Creates a disabled account. The caller must supply an already encoded password.
     * Account provisioning and authentication belong to a later service layer.
     */
    public UserAccount(Employee employee, String username, String email, String passwordHash) {
        this.employee = employee;
        this.username = Objects.requireNonNull(username, "username");
        this.email = email;
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
    }

    @PrePersist
    protected void initializePasswordTimestamp() {
        passwordChangedAt = Instant.now();
    }

    public Employee getEmployee() {
        return employee;
    }

    public String getUsername() {
        return username;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isAccountLocked() {
        return accountLocked;
    }

    public int getFailedLoginAttempts() {
        return failedLoginAttempts;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    public long getCredentialsVersion() { return credentialsVersion; }

    public boolean isPasswordChangeRequired() { return passwordChangeRequired; }

    /** Caller holds the account write lock. The previous hash is never returned. */
    public void replacePassword(String encodedPassword, boolean requireChange) {
        passwordHash = Objects.requireNonNull(encodedPassword, "encodedPassword");
        passwordChangedAt = Instant.now();
        credentialsVersion = Math.incrementExact(credentialsVersion);
        passwordChangeRequired = requireChange;
        failedLoginAttempts = 0;
        accountLocked = false;
    }

    /** Enable an account only after controlled provisioning has assigned its roles. */
    public void enable() {
        enabled = true;
    }

    /** Caller holds the write lock; all previous sessions are invalidated even after re-enabling. */
    public void changeAccess(boolean enabled) {
        this.enabled = enabled;
        credentialsVersion = Math.incrementExact(credentialsVersion);
    }

    public void recordSuccessfulLogin(Instant loggedInAt) {
        failedLoginAttempts = 0;
        lastLoginAt = Objects.requireNonNull(loggedInAt, "loggedInAt");
    }

    public void recordSuccessfulConfirmation() { failedLoginAttempts = 0; }

    /** Called while holding the account's database write lock. */
    public void recordFailedLogin(int maximumAttempts) {
        if (maximumAttempts < 1) {
            throw new IllegalArgumentException("maximumAttempts must be positive");
        }
        failedLoginAttempts = (int) Math.min((long) failedLoginAttempts + 1, maximumAttempts);
        if (failedLoginAttempts >= maximumAttempts) {
            accountLocked = true;
        }
    }
}
