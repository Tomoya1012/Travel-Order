package gov.lgu.hrmis.security;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountAuthenticationService {

    private final UserAccountRepository accounts;
    private final UserRoleRepository roles;
    private final PasswordEncoder passwords;
    private final AuditService audit;
    private final int maximumFailedLoginAttempts;
    private final String dummyPasswordHash;

    public AccountAuthenticationService(UserAccountRepository accounts, UserRoleRepository roles,
            PasswordEncoder passwords, AuditService audit,
            @Value("${hrmis.security.maximum-failed-login-attempts:5}") int maximumFailedLoginAttempts) {
        if (maximumFailedLoginAttempts < 1 || maximumFailedLoginAttempts > 100) {
            throw new IllegalArgumentException("Maximum failed login attempts must be between 1 and 100");
        }
        this.accounts = accounts;
        this.roles = roles;
        this.passwords = passwords;
        this.audit = audit;
        this.maximumFailedLoginAttempts = maximumFailedLoginAttempts;
        this.dummyPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    /** Failure is a result, so the lock counter and audit commit before the provider rejects login. */
    @Transactional
    public Optional<AccountPrincipal> authenticate(String username, String suppliedPassword) {
        return authenticateInternal(username, suppliedPassword, false);
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public Optional<AccountPrincipal> confirmPassword(String username, String suppliedPassword) {
        return authenticateInternal(username, suppliedPassword, true);
    }

    private Optional<AccountPrincipal> authenticateInternal(String username, String suppliedPassword, boolean confirmation) {
        Optional<UserAccount> found = accounts.findByUsernameForAuthentication(username);
        if (found.isEmpty()) {
            passwords.matches("", dummyPasswordHash);
            audit.record(null, "USER_ACCOUNT", null, confirmation ? "REAUTHENTICATION_FAILURE" : "LOGIN_FAILURE", Map.of(), Map.of());
            return Optional.empty();
        }

        UserAccount account = found.orElseThrow();
        boolean passwordMatches = matches(suppliedPassword, account.getPasswordHash());
        if (!account.isEnabled() || account.isAccountLocked()) {
            recordFailure(account, confirmation);
            return Optional.empty();
        }
        if (!passwordMatches) {
            account.recordFailedLogin(maximumFailedLoginAttempts);
            recordFailure(account, confirmation);
            if (account.isAccountLocked()) {
                audit.record(null, "USER_ACCOUNT", account.getId(), "ACCOUNT_LOCKED", Map.of(),
                        Map.of("failedLoginAttempts", account.getFailedLoginAttempts()));
            }
            return Optional.empty();
        }

        if (confirmation) { account.recordSuccessfulConfirmation(); }
        else { account.recordSuccessfulLogin(Instant.now()); }
        var authorities = roles.findAllByUser_Id(account.getId()).stream()
                .map(assignment -> new SimpleGrantedAuthority("ROLE_" + assignment.getRole().getCode().name()))
                .toList();
        audit.record(account.getId(), "USER_ACCOUNT", account.getId(), confirmation ? "REAUTHENTICATION_SUCCESS" : "LOGIN_SUCCESS", Map.of(), Map.of());
        return Optional.of(new AccountPrincipal(account.getId(), account.getUsername(), authorities,
                account.getCredentialsVersion(), account.isPasswordChangeRequired()));
    }

    private boolean matches(String suppliedPassword, String encodedPassword) {
        try {
            return passwords.matches(suppliedPassword, encodedPassword);
        } catch (IllegalArgumentException unsupportedEncoding) {
            // A malformed/unsupported stored hash must never authenticate or escape as a server error.
            passwords.matches("", dummyPasswordHash);
            return false;
        }
    }

    private void recordFailure(UserAccount account, boolean confirmation) {
        audit.record(null, "USER_ACCOUNT", account.getId(), confirmation ? "REAUTHENTICATION_FAILURE" : "LOGIN_FAILURE", Map.of(),
                Map.of("failedLoginAttempts", account.getFailedLoginAttempts()));
    }
}
