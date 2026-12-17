package gov.lgu.hrmis.organization.position;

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
@RequestMapping("/admin/positions")
@PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class PositionController {

    private final PositionService positions;

    public PositionController(PositionService positions) {
        this.positions = positions;
    }

    @InitBinder("positionForm")
    void allowedFields(WebDataBinder binder) {
        binder.setAllowedFields("title", "active", "version");
    }

    @GetMapping
    String list(Model model) {
        model.addAttribute("positions", positions.list());
        return "admin/positions/list";
    }

    @GetMapping("/new")
    String newForm(Model model) {
        model.addAttribute("positionForm", new PositionForm());
        return form(model, null);
    }

    @PostMapping("/new")
    String create(@Valid @ModelAttribute("positionForm") PositionForm positionForm,
            BindingResult errors, Model model, HttpServletResponse response, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            return form(model, null);
        }
        try {
            positions.create(positionForm);
        } catch (DataIntegrityViolationException exception) {
            errors.reject("conflict", "The position could not be saved. Reload the page and try again.");
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            return form(model, null);
        }
        redirect.addFlashAttribute("successMessage", "Position created.");
        return "redirect:/admin/positions";
    }

    @GetMapping("/{id}/edit")
    String editForm(@PathVariable UUID id, Model model) {
        model.addAttribute("positionForm", PositionForm.from(positions.get(id)));
        return form(model, id);
    }

    @PostMapping("/{id}/edit")
    String update(@PathVariable UUID id,
            @Validated(FormValidation.Update.class) @ModelAttribute("positionForm") PositionForm positionForm,
            BindingResult errors, Model model, HttpServletResponse response, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            return form(model, id);
        }
        try {
            positions.update(id, positionForm);
        } catch (MasterDataConflictException exception) {
            errors.reject("conflict", exception.getMessage());
        } catch (OptimisticLockingFailureException exception) {
            errors.reject("conflict", "This position was changed by another administrator. Reload it before saving.");
        } catch (DataIntegrityViolationException exception) {
            errors.reject("conflict", "The position could not be saved. Reload the page and try again.");
        }
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            return form(model, id);
        }
        redirect.addFlashAttribute("successMessage", "Position saved.");
        return "redirect:/admin/positions";
    }

    private String form(Model model, UUID id) {
        model.addAttribute("editing", id != null);
        model.addAttribute("recordId", id);
        return "admin/positions/form";
    }
}
