package gov.lgu.hrmis.identity.service;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.employee.entity.Employee;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.identity.dto.AccountCreateForm;
import gov.lgu.hrmis.identity.dto.PasswordResetForm;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import gov.lgu.hrmis.security.AccountPrincipal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Internal transaction boundary; confirmation is committed separately before any mutation. */
@Service
@Transactional
class AccountWriter {
    private final UserAccountRepository accounts;
    private final UserRoleRepository assignments;
    private final RoleRepository roles;
    private final EmployeeRepository employees;
    private final PasswordEncoder passwords;
    private final AuditService audit;
    @org.springframework.beans.factory.annotation.Autowired private org.springframework.context.ApplicationEventPublisher events;

    public AccountWriter(UserAccountRepository accounts, UserRoleRepository assignments, RoleRepository roles,
            EmployeeRepository employees, PasswordEncoder passwords, AuditService audit) {
        this.accounts = accounts; this.assignments = assignments; this.roles = roles;
        this.employees = employees; this.passwords = passwords; this.audit = audit;
    }

    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public UUID create(AccountPrincipal confirmed, AccountCreateForm form) {
        UserAccount actor = lock(confirmed, confirmed.getUserId()).getFirst();
        requireOperator(actor, confirmed, false);
        requireCurrentRole(actor, List.of(RoleCode.SYSTEM_ADMIN));
        if (accounts.existsByUsername(form.getUsername())
                || (form.getEmail() != null && accounts.existsByEmail(form.getEmail()))) {
            throw new MasterDataConflictException("An account already uses this username or email address.");
        }
        Employee employee = null;
        if (form.getEmployeeId() != null) {
            employee = employees.findById(form.getEmployeeId())
                    .orElseThrow(() -> new AccountOperationException("Select an existing employee."));
            if (!employee.isActive()) { throw new AccountOperationException("Select an active employee."); }
            if (accounts.existsByEmployee_Id(employee.getId())) {
                throw new MasterDataConflictException("This employee already has an account.");
            }
        }
        String encoded = passwords.encode(form.getTemporaryPassword());
        UserAccount account = new UserAccount(employee, form.getUsername(), form.getEmail(), encoded);
        account.replacePassword(encoded, true);
        account.enable();
        accounts.saveAndFlush(account);
        for (RoleCode code : form.getRoles()) {
            Role role = roles.findByCode(code).orElseThrow(() -> new AccountOperationException("A selected role is unavailable."));
            assignments.saveAndFlush(new UserRole(account, role, actor));
            audit.record(actor.getId(), "USER_ACCOUNT", account.getId(), "ROLE_ASSIGNED", null, Map.of("role", code.name()));
        }
        audit.record(actor.getId(), "USER_ACCOUNT", account.getId(), "ACCOUNT_CREATED", null,
                Map.of("username", account.getUsername(), "enabled", true, "passwordChangeRequired", true));
        return account.getId();
    }

    @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
    public void reset(AccountPrincipal confirmed, UUID id, PasswordResetForm form) {
        List<UserAccount> locked = lock(confirmed, id);
        UserAccount actor = byId(locked, confirmed.getUserId());
        requireOperator(actor, confirmed, false);
        requireCurrentRole(actor, List.of(RoleCode.HR, RoleCode.SYSTEM_ADMIN));
        UserAccount account = byId(locked, id);
        if (form.getCredentialsVersion() == null || form.getCredentialsVersion() != account.getCredentialsVersion()) {
            throw new MasterDataConflictException("This account's credentials changed. Reload the account before resetting its password.");
        }
        Map<String, Object> before = state(account);
        rejectUnchangedPassword(account, form.getTemporaryPassword());
        account.replacePassword(passwords.encode(form.getTemporaryPassword()), true);
        accounts.saveAndFlush(account);
        audit.record(actor.getId(), "USER_ACCOUNT", id, "PASSWORD_RESET", before,
                Map.of("credentialsVersion", account.getCredentialsVersion(), "passwordChangeRequired", true,
                        "locked", false, "enabled", account.isEnabled(), "identityVerified", true, "reference", form.getReason()));
        events.publishEvent(new gov.lgu.hrmis.security.LoginAttemptThrottle.CredentialsChanged(account.getUsername()));
    }

    @PreAuthorize("isAuthenticated()")
    public void changeOwnPassword(AccountPrincipal confirmed, String newPassword) {
        UserAccount actor = lock(confirmed, confirmed.getUserId()).getFirst();
        requireOperator(actor, confirmed, true);
        Map<String, Object> before = state(actor);
        rejectUnchangedPassword(actor, newPassword);
        actor.replacePassword(passwords.encode(newPassword), false);
        accounts.saveAndFlush(actor);
        audit.record(actor.getId(), "USER_ACCOUNT", actor.getId(), "PASSWORD_CHANGED", before, state(actor));
        events.publishEvent(new gov.lgu.hrmis.security.LoginAttemptThrottle.CredentialsChanged(actor.getUsername()));
    }

    private List<UserAccount> lock(AccountPrincipal confirmed, UUID targetId) {
        return accounts.lockForAccountOperation(List.of(confirmed.getUserId(), targetId));
    }

    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public void edit(AccountPrincipal confirmed, UUID id, gov.lgu.hrmis.identity.dto.AccountEditForm form) {
        List<UserAccount> locked = lock(confirmed, id);
        UserAccount actor = byId(locked, confirmed.getUserId());
        requireOperator(actor, confirmed, false);
        requireCurrentRole(actor, List.of(RoleCode.SYSTEM_ADMIN));
        UserAccount target = byId(locked, id);
        if (form.getCredentialsVersion() == null || form.getCredentialsVersion() != target.getCredentialsVersion()) {
            throw new MasterDataConflictException("Account access changed. Reload before saving.");
        }
        if (actor.getId().equals(id) && (!form.isEnabled() || !form.getRoles().contains(RoleCode.SYSTEM_ADMIN))) {
            throw new AccountOperationException("Ask another System Admin to disable your account or remove your administrator role.");
        }
        var existing = assignments.findAllByUser_Id(id);
        var previous = existing.stream().map(value -> value.getRole().getCode()).collect(java.util.stream.Collectors.toSet());
        if (target.isEnabled() == form.isEnabled() && previous.equals(form.getRoles())) { return; }
        if (target.isEnabled() != form.isEnabled()) {
            audit.record(actor.getId(), "USER_ACCOUNT", id, form.isEnabled() ? "ACCOUNT_ENABLED" : "ACCOUNT_DISABLED",
                    Map.of("enabled", target.isEnabled()), Map.of("enabled", form.isEnabled()));
        }
        for (UserRole assignment : existing) {
            RoleCode code = assignment.getRole().getCode();
            if (!form.getRoles().contains(code)) {
                assignments.delete(assignment);
                audit.record(actor.getId(), "USER_ACCOUNT", id, "ROLE_REMOVED", Map.of("role", code.name()), null);
            }
        }
        for (RoleCode code : form.getRoles()) {
            if (!previous.contains(code)) {
                Role role = roles.findByCode(code).orElseThrow(() -> new AccountOperationException("Role unavailable."));
                assignments.save(new UserRole(target, role, actor));
                audit.record(actor.getId(), "USER_ACCOUNT", id, "ROLE_ASSIGNED", null, Map.of("role", code.name()));
            }
        }
        target.changeAccess(form.isEnabled());
        accounts.saveAndFlush(target);
    }

    private UserAccount byId(List<UserAccount> values, UUID id) {
        return values.stream().filter(value -> value.getId().equals(id)).findFirst()
                .orElseThrow(() -> new MasterDataNotFoundException("Account not found."));
    }

    private void requireOperator(UserAccount actor, AccountPrincipal confirmed, boolean allowRequiredChange) {
        if (!actor.getId().equals(confirmed.getUserId()) || !actor.isEnabled() || actor.isAccountLocked()
                || actor.getCredentialsVersion() != confirmed.getCredentialsVersion()
                || (!allowRequiredChange && actor.isPasswordChangeRequired())) {
            throw new AccessDeniedException("Sign in again before performing this action.");
        }
    }

    private void requireCurrentRole(UserAccount actor, List<RoleCode> allowed) {
        if (assignments.findAllByUser_Id(actor.getId()).stream().noneMatch(value -> allowed.contains(value.getRole().getCode()))) {
            throw new AccessDeniedException("Your account is not permitted to perform this action.");
        }
    }

    private void rejectUnchangedPassword(UserAccount account, String replacement) {
        boolean same;
        try { same = passwords.matches(replacement, account.getPasswordHash()); }
        catch (IllegalArgumentException unsupportedHash) { same = false; }
        if (same) { throw new AccountOperationException("Choose a different password from the current password."); }
    }

    private Map<String, Object> state(UserAccount account) {
        return Map.of("credentialsVersion", account.getCredentialsVersion(), "passwordChangeRequired", account.isPasswordChangeRequired(),
                "locked", account.isAccountLocked(), "enabled", account.isEnabled());
    }
}
