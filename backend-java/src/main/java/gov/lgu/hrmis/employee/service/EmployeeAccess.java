package gov.lgu.hrmis.employee.service;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Explicit policy for personnel data; organizational administration does not imply access. */
public class EmployeeAccess {
    private final Set<String> roles;

    public EmployeeAccess(String configuredRoles) {
        roles = Arrays.stream(configuredRoles.split(",")).map(String::strip)
                .filter(value -> !value.isEmpty()).collect(Collectors.toUnmodifiableSet());
        if (!Set.of("HR", "SYSTEM_ADMIN").containsAll(roles)) {
            throw new IllegalArgumentException("Employee maintenance roles must be HR and/or SYSTEM_ADMIN");
        }
    }

    public boolean canMaintain(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && authentication.getAuthorities().stream()
                        .anyMatch(authority -> roles.stream().anyMatch(role -> authority.getAuthority().equals("ROLE_" + role)));
    }

    public boolean canMaintainCurrentUser() {
        return canMaintain(SecurityContextHolder.getContext().getAuthentication());
    }

}
