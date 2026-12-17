package gov.lgu.hrmis.identity.service;

import gov.lgu.hrmis.identity.dto.AccountCreateForm;
import gov.lgu.hrmis.identity.dto.PasswordChangeForm;
import gov.lgu.hrmis.identity.dto.PasswordResetForm;
import gov.lgu.hrmis.security.AccountAuthenticationService;
import gov.lgu.hrmis.security.AccountPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class AccountManagementService {
    private final AccountAuthenticationService authentication;
    private final AccountWriter writer;

    public AccountManagementService(AccountAuthenticationService authentication, AccountWriter writer) {
        this.authentication = authentication; this.writer = writer;
    }

    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public UUID create(@NotNull @Valid AccountCreateForm form) {
        PasswordRules.validate(form.getTemporaryPassword(), form.getConfirmPassword());
        return writer.create(confirm(form.getOperatorPassword(), false), form);
    }

    @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
    public void reset(@NotNull UUID id, @NotNull @Valid PasswordResetForm form) {
        PasswordRules.validate(form.getTemporaryPassword(), form.getConfirmPassword());
        if (!form.isIdentityVerified()) { throw new AccountOperationException("Verify the requester's identity before resetting their password."); }
        writer.reset(confirm(form.getOperatorPassword(), false), id, form);
    }

    @PreAuthorize("isAuthenticated()")
    public void changeOwnPassword(@NotNull @Valid PasswordChangeForm form) {
        PasswordRules.validate(form.getNewPassword(), form.getConfirmPassword());
        writer.changeOwnPassword(confirm(form.getCurrentPassword(), true), form.getNewPassword());
    }

    private AccountPrincipal confirm(String password, boolean allowRequiredChange) {
        var current = SecurityContextHolder.getContext().getAuthentication();
        if (!(current.getPrincipal() instanceof AccountPrincipal session)
                || (!allowRequiredChange && session.isPasswordChangeRequired())) {
            throw new AccessDeniedException("Complete your password change before continuing.");
        }
        if (password == null || password.isBlank()) { throw new AccountOperationException("Enter your current password to confirm this action."); }
        // This service has no surrounding transaction: failed confirmations and their lock counters commit.
        AccountPrincipal confirmed = authentication.confirmPassword(session.getUsername(), password)
                .orElseThrow(() -> new AccountOperationException("Your password could not be confirmed. Please sign in again if your account is locked."));
        if (!session.getUserId().equals(confirmed.getUserId()) || session.getCredentialsVersion() != confirmed.getCredentialsVersion()) {
            throw new AccessDeniedException("Your session has expired. Sign in again.");
        }
        return confirmed;
    }

    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public void edit(@NotNull UUID id, @NotNull @Valid gov.lgu.hrmis.identity.dto.AccountEditForm form) {
        writer.edit(confirm(form.getOperatorPassword(), false), id, form);
    }
}
