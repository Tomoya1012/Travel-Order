package gov.lgu.hrmis.identity.controller;

import gov.lgu.hrmis.identity.dto.AccountCreateForm;
import gov.lgu.hrmis.identity.dto.PasswordResetForm;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.service.AccountDirectory;
import gov.lgu.hrmis.identity.service.AccountManagementService;
import gov.lgu.hrmis.identity.service.AccountOperationException;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.security.AccountPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/accounts")
@PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class AccountController {
    private final AccountDirectory directory;
    private final AccountManagementService management;

    public AccountController(AccountDirectory directory, AccountManagementService management) {
        this.directory = directory; this.management = management;
    }

    @ModelAttribute("administrator")
    boolean administrator(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_SYSTEM_ADMIN"));
    }

    @InitBinder("accountForm")
    void createFields(WebDataBinder binder) {
        binder.setAllowedFields("username", "email", "employeeId", "roles", "temporaryPassword", "confirmPassword", "operatorPassword");
    }

    @InitBinder("resetForm")
    void resetFields(WebDataBinder binder) {
        binder.setAllowedFields("temporaryPassword", "confirmPassword", "operatorPassword", "reason", "identityVerified", "credentialsVersion");
    }

    @GetMapping
    String list(Model model) {
        model.addAttribute("accounts", directory.list());
        return "accounts/list";
    }

    @GetMapping("/new")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    String newForm(Model model) {
        model.addAttribute("accountForm", new AccountCreateForm());
        return creationForm(model);
    }

    @PostMapping("/new")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    String create(@Valid @ModelAttribute("accountForm") AccountCreateForm form, BindingResult errors,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            clear(form); response.setStatus(400); return creationForm(model);
        }
        try {
            management.create(form);
        } catch (AccountOperationException failure) {
            errors.reject("account", failure.getMessage()); response.setStatus(400);
        } catch (MasterDataConflictException failure) {
            errors.reject("conflict", failure.getMessage()); response.setStatus(409);
        } catch (DataIntegrityViolationException failure) {
            errors.reject("conflict", "The account could not be saved. Check for an existing username, email, or employee account.");
            response.setStatus(409);
        } finally { clear(form); }
        if (errors.hasErrors()) { return creationForm(model); }
        redirect.addFlashAttribute("successMessage", "Account created. Give the temporary password to the verified user through your approved private channel. They must change it when signing in.");
        return "redirect:/accounts";
    }

    @GetMapping("/{id}/reset")
    String resetForm(@PathVariable UUID id, Model model) {
        var account = directory.get(id);
        PasswordResetForm form = new PasswordResetForm();
        form.setCredentialsVersion(account.credentialsVersion());
        model.addAttribute("resetForm", form);
        model.addAttribute("account", account);
        return "accounts/reset";
    }

    @PostMapping("/{id}/reset")
    String reset(@PathVariable UUID id, @Valid @ModelAttribute("resetForm") PasswordResetForm form,
            BindingResult errors, Model model, HttpServletRequest request, HttpServletResponse response,
            Authentication authentication, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            clear(form); response.setStatus(400); model.addAttribute("account", directory.get(id)); return "accounts/reset";
        }
        try {
            management.reset(id, form);
        } catch (AccountOperationException failure) {
            errors.reject("reset", failure.getMessage()); response.setStatus(400);
        } catch (MasterDataConflictException failure) {
            errors.reject("conflict", failure.getMessage()); response.setStatus(409);
        } catch (DataIntegrityViolationException failure) {
            errors.reject("reset", "The password could not be reset. Reload the account and try again."); response.setStatus(409);
        } finally { clear(form); }
        if (errors.hasErrors()) {
            model.addAttribute("account", directory.get(id)); return "accounts/reset";
        }
        if (authentication.getPrincipal() instanceof AccountPrincipal principal && principal.getUserId().equals(id)) {
            new SecurityContextLogoutHandler().logout(request, response, authentication);
            return "redirect:/login?passwordReset";
        }
        redirect.addFlashAttribute("successMessage", "Password reset. Previous sessions are invalid, and the user must change the temporary password at sign-in.");
        return "redirect:/accounts";
    }

    private String creationForm(Model model) {
        model.addAttribute("employees", directory.employeeOptions());
        model.addAttribute("availableRoles", RoleCode.values());
        return "accounts/new";
    }

    @InitBinder("editForm")
    void editFields(WebDataBinder binder) {
        binder.setAllowedFields("enabled", "roles", "credentialsVersion", "operatorPassword");
    }

    @GetMapping("/{id}/edit")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    String editForm(@PathVariable UUID id, Model model) {
        var account = directory.get(id);
        var form = new gov.lgu.hrmis.identity.dto.AccountEditForm();
        form.setEnabled(account.enabled());
        form.setCredentialsVersion(account.credentialsVersion());
        form.setRoles(account.roles().stream().map(RoleCode::valueOf).collect(java.util.stream.Collectors.toSet()));
        model.addAttribute("editForm", form);
        return editingForm(id, model);
    }

    @PostMapping("/{id}/edit")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    String edit(@PathVariable UUID id, @Valid @ModelAttribute("editForm") gov.lgu.hrmis.identity.dto.AccountEditForm form,
            BindingResult errors, Model model, HttpServletResponse response, RedirectAttributes redirect) {
        if (!errors.hasErrors()) {
            try { management.edit(id, form); }
            catch (AccountOperationException failure) { errors.reject("account", failure.getMessage()); }
            catch (MasterDataConflictException | DataIntegrityViolationException failure) {
                errors.reject("conflict", "Account access could not be saved. Reload and try again."); response.setStatus(409);
            }
        }
        form.setOperatorPassword(null);
        if (errors.hasErrors()) {
            if (response.getStatus() != 409) { response.setStatus(400); }
            return editingForm(id, model);
        }
        redirect.addFlashAttribute("successMessage", "Account access saved. Affected users must sign in again.");
        return "redirect:/accounts";
    }

    private String editingForm(UUID id, Model model) {
        model.addAttribute("account", directory.get(id));
        model.addAttribute("availableRoles", RoleCode.values());
        return "accounts/edit";
    }

    private void clear(AccountCreateForm form) {
        form.setTemporaryPassword(null); form.setConfirmPassword(null); form.setOperatorPassword(null);
    }

    private void clear(PasswordResetForm form) {
        form.setTemporaryPassword(null); form.setConfirmPassword(null); form.setOperatorPassword(null);
    }
}
