package gov.lgu.hrmis.leave.type;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletResponse;
@Controller @RequestMapping("/admin/leave-types") @PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class LeaveTypeController {
    private final LeaveTypeService service;
    public LeaveTypeController(LeaveTypeService service) { this.service=service; }
    @InitBinder("form") void fields(org.springframework.web.bind.WebDataBinder binder) {
        binder.setAllowedFields("code","name","description","active","creditBased","version");
    }
    @ModelAttribute("administrator") boolean administrator() { return true; }
    @GetMapping String list(Model model) { model.addAttribute("types",service.list());return "leave/types"; }
    @GetMapping("/new") String newForm(Model model) { model.addAttribute("form",new LeaveTypeForm());return "leave/type-form"; }
    @GetMapping("/{id}/edit") String edit(@PathVariable UUID id,Model model) {
        var t=service.get(id);var f=new LeaveTypeForm();f.setCode(t.code());f.setName(t.name());f.setDescription(t.description());
        f.setActive(t.active());f.setCreditBased(t.creditBased());f.setVersion(t.version());model.addAttribute("form",f);model.addAttribute("recordId",id);return "leave/type-form";
    }
    @PostMapping({"/new","/{id}/edit"}) String save(@PathVariable(required=false) UUID id,@Valid @ModelAttribute("form") LeaveTypeForm form,
            BindingResult errors,Model model,HttpServletResponse response) {
        if (errors.hasErrors()) { model.addAttribute("recordId",id);response.setStatus(400);return "leave/type-form"; }
        service.save(id,form);return "redirect:/admin/leave-types";
    }
}
