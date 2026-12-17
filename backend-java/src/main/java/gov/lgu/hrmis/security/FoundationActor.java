package gov.lgu.hrmis.security;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.repository.*;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
/** Recheck the persisted actor under the same ordered locks used by account administration. */
@Service
public class FoundationActor {
    private final UserAccountRepository accounts;
    private final UserRoleRepository roles;
    public FoundationActor(UserAccountRepository accounts,UserRoleRepository roles) { this.accounts=accounts; this.roles=roles; }
    @Transactional(propagation=Propagation.MANDATORY)
    public UUID requireAny(RoleCode... allowed) {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null) {
            for (RoleCode role:allowed) {
                if (authentication.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_"+role.name()))) {
                    return require(role);
                }
            }
        }
        throw new AccessDeniedException("Your role cannot perform this operation.");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public UUID require(RoleCode role, UUID... relatedUsers) {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if (authentication==null || !(authentication.getPrincipal() instanceof AccountPrincipal principal)) {
            throw new AccessDeniedException("Sign in again.");
        }
        List<UUID> ids=new ArrayList<>(Arrays.asList(relatedUsers)); ids.add(principal.getUserId());
        var actor=accounts.lockForAccountOperation(ids).stream().filter(a->a.getId().equals(principal.getUserId())).findFirst()
            .orElseThrow(()->new AccessDeniedException("Account unavailable."));
        if (!actor.isEnabled() || actor.isAccountLocked() || actor.isPasswordChangeRequired()
                || actor.getCredentialsVersion()!=principal.getCredentialsVersion()
                || roles.findAllByUser_Id(actor.getId()).stream().noneMatch(r->r.getRole().getCode()==role)) {
            throw new AccessDeniedException("Your session or role has changed. Sign in again.");
        }
        return actor.getId();
    }
}
