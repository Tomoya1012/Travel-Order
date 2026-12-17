package gov.lgu.hrmis.identity.controller;

import gov.lgu.hrmis.identity.dto.PasswordChangeForm;
import gov.lgu.hrmis.identity.service.AccountManagementService;
import gov.lgu.hrmis.identity.service.AccountOperationException;
import gov.lgu.hrmis.security.AccountPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

@Controller
@RequestMapping("/account/password")
@PreAuthorize("isAuthenticated()")
public class PasswordController {
    private final AccountManagementService management;

    public PasswordController(AccountManagementService management) { this.management = management; }

    @InitBinder("passwordForm")
    void fields(WebDataBinder binder) { binder.setAllowedFields("currentPassword", "newPassword", "confirmPassword"); }

    @ModelAttribute("changeRequired")
    boolean required(Authentication authentication) {
        return authentication != null && authentication.getPrincipal() instanceof AccountPrincipal principal
                && principal.isPasswordChangeRequired();
    }

    @GetMapping
    String form(Model model) { model.addAttribute("passwordForm", new PasswordChangeForm()); return "accounts/password"; }

    @PostMapping
    String change(@ModelAttribute("passwordForm") PasswordChangeForm form, BindingResult errors,
            Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        try { management.changeOwnPassword(form); }
        catch (AccountOperationException failure) { errors.reject("password", failure.getMessage()); response.setStatus(400); }
        catch (DataIntegrityViolationException failure) {
            errors.reject("password", "The password could not be saved. Try again or contact HR or System Admin."); response.setStatus(409);
        } finally { form.setCurrentPassword(null); form.setNewPassword(null); form.setConfirmPassword(null); }
        if (errors.hasErrors()) { return "accounts/password"; }
        new SecurityContextLogoutHandler().logout(request, response, authentication);
        return "redirect:/login?passwordChanged";
    }
}
