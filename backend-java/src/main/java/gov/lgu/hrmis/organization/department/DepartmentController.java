package gov.lgu.hrmis.organization.department;

import gov.lgu.hrmis.organization.FormValidation;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/departments")
@PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class DepartmentController {

    private final DepartmentService departments;

    public DepartmentController(DepartmentService departments) {
        this.departments = departments;
    }

    @InitBinder("departmentForm")
    void allowedFields(WebDataBinder binder) {
        binder.setAllowedFields("code", "name", "active", "version");
    }

    @GetMapping
    String list(Model model) {
        model.addAttribute("departments", departments.list());
        return "admin/departments/list";
    }

    @GetMapping("/new")
    String newForm(Model model) {
        model.addAttribute("departmentForm", new DepartmentForm());
        return form(model, null);
    }

    @PostMapping("/new")
    String create(@Valid @ModelAttribute("departmentForm") DepartmentForm departmentForm,
            BindingResult errors, Model model, HttpServletResponse response, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            return form(model, null);
        }
        try {
            departments.create(departmentForm);
        } catch (MasterDataConflictException exception) {
            errors.reject("conflict", exception.getMessage());
        } catch (DataIntegrityViolationException exception) {
            errors.reject("conflict", "The department could not be saved. Its code may already be in use.");
        }
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            return form(model, null);
        }
        redirect.addFlashAttribute("successMessage", "Department created.");
        return "redirect:/admin/departments";
    }

    @GetMapping("/{id}/edit")
    String editForm(@PathVariable UUID id, Model model) {
        model.addAttribute("departmentForm", DepartmentForm.from(departments.get(id)));
        return form(model, id);
    }

    @PostMapping("/{id}/edit")
    String update(@PathVariable UUID id,
            @Validated(FormValidation.Update.class) @ModelAttribute("departmentForm") DepartmentForm departmentForm,
            BindingResult errors, Model model, HttpServletResponse response, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            return form(model, id);
        }
        try {
            departments.update(id, departmentForm);
        } catch (MasterDataConflictException exception) {
            errors.reject("conflict", exception.getMessage());
        } catch (OptimisticLockingFailureException exception) {
            errors.reject("conflict", "This department was changed by another administrator. Reload it before saving.");
        } catch (DataIntegrityViolationException exception) {
            errors.reject("conflict", "The department could not be saved. Its code may already be in use.");
        }
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            return form(model, id);
        }
        redirect.addFlashAttribute("successMessage", "Department saved.");
        return "redirect:/admin/departments";
    }

    private String form(Model model, UUID id) {
        model.addAttribute("editing", id != null);
        model.addAttribute("recordId", id);
        return "admin/departments/form";
    }
}
