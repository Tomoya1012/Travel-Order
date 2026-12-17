package gov.lgu.hrmis.leave.application;
import gov.lgu.hrmis.security.*;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*;
import jakarta.persistence.*;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
@Component("leaveOwner")
public class LeaveOwner {
    private final UserAccountRepository users;
    private final UserRoleRepository roles;
    private final FoundationActor actors;
    @PersistenceContext private EntityManager em;
    public LeaveOwner(UserAccountRepository users,UserRoleRepository roles,FoundationActor actors) {this.users=users;this.roles=roles;this.actors=actors;}
    public boolean available() {
        var a=SecurityContextHolder.getContext().getAuthentication();
        return a!=null && a.getAuthorities().stream().anyMatch(r->r.getAuthority().equals("ROLE_EMPLOYEE"));
    }
    public AccountPrincipal principal() {
        var a=SecurityContextHolder.getContext().getAuthentication();
        if(a==null||!available()||!(a.getPrincipal() instanceof AccountPrincipal p)) throw new AccessDeniedException("Employee self-service requires your own employee account.");
        return p;
    }
    @Transactional(readOnly=true)
    public UserAccount current() {
        var p=principal();var u=users.findById(p.getUserId()).orElseThrow(()->new AccessDeniedException("Account unavailable."));
        if(!u.isEnabled()||u.isAccountLocked()||u.isPasswordChangeRequired()||u.getCredentialsVersion()!=p.getCredentialsVersion()
            ||u.getEmployee()==null||!u.getEmployee().isActive()
            ||roles.findAllByUser_Id(u.getId()).stream().noneMatch(r->r.getRole().getCode()==RoleCode.EMPLOYEE))
            throw new AccessDeniedException("An active linked employee account is required.");
        return u;
    }
    @Transactional(readOnly=true)
    public boolean isOwn(UUID employeeId) {
        try { return employeeId!=null&&current().getEmployee().getId().equals(employeeId); }
        catch(AccessDeniedException denied) { return false; }
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public UserAccount lock() {
        actors.require(RoleCode.EMPLOYEE);
        var u=current();
        em.refresh(u.getEmployee(),LockModeType.PESSIMISTIC_WRITE);
        if(!u.getEmployee().isActive()) throw new AccessDeniedException("Employee is inactive.");
        return u;
    }
}
