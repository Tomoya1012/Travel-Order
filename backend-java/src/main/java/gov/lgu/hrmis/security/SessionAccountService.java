package gov.lgu.hrmis.security;

import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import java.util.stream.Collectors;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SessionAccountService {

    private final UserAccountRepository accounts;
    private final UserRoleRepository roles;

    public SessionAccountService(UserAccountRepository accounts, UserRoleRepository roles) {
        this.accounts = accounts;
        this.roles = roles;
    }

    /** Any account or role change requires a fresh login before the next protected request. */
    @Transactional(readOnly = true)
    public boolean isCurrent(AccountPrincipal principal) {
        if (principal.getUserId() == null) {
            return false;
        }
        var found = accounts.findById(principal.getUserId());
        if (found.isEmpty()) {
            return false;
        }
        var account = found.orElseThrow();
        if (!account.isEnabled() || account.isAccountLocked()
                || account.getCredentialsVersion() != principal.getCredentialsVersion()
                || account.isPasswordChangeRequired() != principal.isPasswordChangeRequired()
                || !account.getUsername().equals(principal.getUsername())) {
            return false;
        }
        var currentRoles = roles.findAllByUser_Id(account.getId()).stream()
                .map(assignment -> "ROLE_" + assignment.getRole().getCode().name())
                .collect(Collectors.toSet());
        var sessionRoles = principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        return currentRoles.equals(sessionRoles);
    }
}
