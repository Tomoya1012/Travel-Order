package gov.lgu.hrmis.identity.service;

import org.springframework.security.core.context.SecurityContextHolder;

public class AccountAccess {
    public boolean isAdministrator() {
        var a=SecurityContextHolder.getContext().getAuthentication();
        return a!=null && a.isAuthenticated() && a.getAuthorities().stream().anyMatch(r->r.getAuthority().equals("ROLE_SYSTEM_ADMIN"));
    }
    public boolean canUseApprovingAuthorityLeave() {
        var a=SecurityContextHolder.getContext().getAuthentication();
        return a!=null && a.isAuthenticated() && a.getAuthorities().stream().anyMatch(r->r.getAuthority().equals("ROLE_MAYOR")||r.getAuthority().equals("ROLE_VICE_MAYOR"));
    }
    public boolean canUseDepartmentHeadLeave() {
        var a=SecurityContextHolder.getContext().getAuthentication();
        return a!=null && a.isAuthenticated() && a.getAuthorities().stream().anyMatch(r->r.getAuthority().equals("ROLE_DEPARTMENT_HEAD"));
    }
    public boolean canUseEmployeeLeave() {
        var a=SecurityContextHolder.getContext().getAuthentication();
        return a!=null && a.isAuthenticated() && a.getAuthorities().stream().anyMatch(r->r.getAuthority().equals("ROLE_EMPLOYEE"));
    }
    public boolean canMaintainCredits() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_HR"));
    }
    public boolean canRecoverCurrentUser() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream().anyMatch(authority ->
                    authority.getAuthority().equals("ROLE_HR") || authority.getAuthority().equals("ROLE_SYSTEM_ADMIN"));
    }
}
