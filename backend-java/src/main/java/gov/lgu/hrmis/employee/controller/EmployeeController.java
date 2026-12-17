package gov.lgu.hrmis.employee.controller;

import gov.lgu.hrmis.employee.dto.EmployeeForm;
import gov.lgu.hrmis.employee.service.EmployeeService;
import gov.lgu.hrmis.employee.service.EmployeeValidationException;
import gov.lgu.hrmis.organization.FormValidation;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/employees")
@PreAuthorize("@employeeAccess.canMaintain(authentication)")
public class EmployeeController {
    private final EmployeeService employees;

    public EmployeeController(EmployeeService employees) { this.employees = employees; }

    @ModelAttribute("administrator")
    boolean administrator(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_SYSTEM_ADMIN"));
    }

    @InitBinder("employeeForm")
    void allowedFields(WebDataBinder binder) {
        binder.setAllowedFields("employeeNo", "departmentId", "positionId", "lastName", "firstName",
                "middleName", "suffix", "salary", "employmentStatus", "dateHired", "active", "version");
    }

    @GetMapping
    String list(Model model) {
        model.addAttribute("employees", employees.list());
        return "employees/list";
    }

    @GetMapping("/new")
    String newForm(Model model) {
        model.addAttribute("employeeForm", new EmployeeForm());
        return form(model, null);
    }

    @GetMapping("/{id}/edit")
    String editForm(@PathVariable UUID id, Model model) {
        model.addAttribute("employeeForm", EmployeeForm.from(employees.get(id)));
        return form(model, id);
    }

    @PostMapping("/new")
    String create(@Valid @ModelAttribute("employeeForm") EmployeeForm data, BindingResult errors,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        return save(null, data, errors, model, response, redirect);
    }

    @PostMapping("/{id}/edit")
    String update(@PathVariable UUID id,
            @Validated(FormValidation.Update.class) @ModelAttribute("employeeForm") EmployeeForm data,
            BindingResult errors, Model model, HttpServletResponse response, RedirectAttributes redirect) {
        return save(id, data, errors, model, response, redirect);
    }

    private String save(UUID id, EmployeeForm data, BindingResult errors, Model model,
            HttpServletResponse response, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            response.setStatus(400);
            return form(model, id);
        }
        try {
            if (id == null) { employees.create(data); } else { employees.update(id, data); }
        } catch (EmployeeValidationException failure) {
            errors.reject("assignment", failure.getMessage());
            response.setStatus(400);
        } catch (MasterDataConflictException failure) {
            errors.reject("conflict", failure.getMessage());
            response.setStatus(409);
        } catch (OptimisticLockingFailureException failure) {
            errors.reject("conflict", "This employee was changed by another user. Reload the saved version before editing.");
            response.setStatus(409);
        } catch (DataIntegrityViolationException failure) {
            errors.reject("conflict", "The employee could not be saved. Check that the employee number is unique and reload the form.");
            response.setStatus(409);
        }
        if (errors.hasErrors()) { return form(model, id); }
        redirect.addFlashAttribute("successMessage", id == null ? "Employee created." : "Employee saved.");
        return "redirect:/employees";
    }

    private String form(Model model, UUID id) {
        model.addAttribute("editing", id != null);
        model.addAttribute("recordId", id);
        model.addAttribute("departments", employees.departmentOptions(id));
        model.addAttribute("positions", employees.positionOptions(id));
        return "employees/form";
    }
}
