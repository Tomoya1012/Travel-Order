package gov.lgu.hrmis.identity.authority;
import gov.lgu.hrmis.identity.entity.AuthorityType;
import gov.lgu.hrmis.identity.service.AccountDirectory;
import gov.lgu.hrmis.organization.department.DepartmentService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletResponse;
@Controller @RequestMapping("/admin/signing-authorities") @PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class SigningAuthorityController {
    private final SigningAuthorityService service;
    private final AccountDirectory accounts;
    private final DepartmentService departments;
    public SigningAuthorityController(SigningAuthorityService service,AccountDirectory accounts,DepartmentService departments) {
        this.service=service;this.accounts=accounts;this.departments=departments;
    }
    @ModelAttribute("administrator") boolean administrator() { return true; }
    @InitBinder("form") void fields(org.springframework.web.bind.WebDataBinder binder) {
        binder.setAllowedFields("authorityType","userId","departmentId","effectiveFrom","effectiveTo","active","version");
    }
    @GetMapping String list(Model model) { model.addAttribute("authorities",service.list());return "authorities/list"; }
    @GetMapping("/new") String newForm(Model model) { model.addAttribute("form",new AuthorityForm());return form(model); }
    @GetMapping("/{id}/edit") String edit(@PathVariable UUID id,Model model) {
        var a=service.get(id);var f=new AuthorityForm();f.setAuthorityType(a.authorityType());f.setUserId(a.userId());f.setDepartmentId(a.departmentId());
        f.setEffectiveFrom(a.effectiveFrom());f.setEffectiveTo(a.effectiveTo());f.setActive(a.active());f.setVersion(a.version());
        model.addAttribute("form",f);model.addAttribute("recordId",id);return form(model);
    }
    @PostMapping({"/new","/{id}/edit"}) String save(@PathVariable(required=false) UUID id,@Valid @ModelAttribute("form") AuthorityForm value,
            BindingResult errors,Model model,HttpServletResponse response) {
        if(errors.hasErrors()) { model.addAttribute("recordId",id);response.setStatus(400);return form(model); }
        service.save(id,value);return "redirect:/admin/signing-authorities";
    }
    private String form(Model model) {
        model.addAttribute("types",AuthorityType.values());model.addAttribute("accounts",accounts.list());model.addAttribute("departments",departments.list());return "authorities/form";
    }
}
