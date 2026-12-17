package gov.lgu.hrmis.leave.account;
import gov.lgu.hrmis.leave.transaction.*;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletResponse;
@Controller @RequestMapping("/leave-credits") @PreAuthorize("hasRole('HR')")
public class LeaveCreditController {
    private final LeaveCreditService service;
    public LeaveCreditController(LeaveCreditService service) { this.service=service; }
    @InitBinder("form") void fields(org.springframework.web.bind.WebDataBinder binder) {
        binder.setAllowedFields("employeeId","leaveTypeId","amount","effectiveDate","source","reference","remarks","verified","type","compensatesId");
    }
    @ModelAttribute("administrator") boolean administrator(Authentication a) { return a.getAuthorities().stream().anyMatch(r->r.getAuthority().equals("ROLE_SYSTEM_ADMIN")); }
    @GetMapping String list(Model model) { model.addAttribute("accounts",service.list());return "leave/accounts"; }
    @GetMapping("/opening") String opening(Model model) { model.addAttribute("form",new OpeningBalanceForm());return openingForm(model); }
    @PostMapping("/opening") String initialize(@Valid @ModelAttribute("form") OpeningBalanceForm form,BindingResult errors,Model model,HttpServletResponse response) {
        if(errors.hasErrors()) { response.setStatus(400);return openingForm(model); }
        return "redirect:/leave-credits/"+service.initialize(form);
    }
    @GetMapping("/{id}") String ledger(@PathVariable UUID id,Model model) {
        model.addAttribute("form",new AdjustmentForm());return ledgerForm(id,model);
    }
    @PostMapping("/{id}/adjustments") String adjust(@PathVariable UUID id,@Valid @ModelAttribute("form") AdjustmentForm form,
            BindingResult errors,Model model,HttpServletResponse response) {
        if(errors.hasErrors()) { response.setStatus(400);return ledgerForm(id,model); }
        service.adjust(id,form);return "redirect:/leave-credits/"+id;
    }
    private String openingForm(Model model) { model.addAttribute("employees",service.employeeOptions());model.addAttribute("types",service.typeOptions());return "leave/opening"; }
    private String ledgerForm(UUID id,Model model) { model.addAttribute("account",service.get(id));model.addAttribute("transactions",service.ledger(id));return "leave/ledger"; }
}
