package gov.lgu.hrmis.leave.application;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Controller @RequestMapping("/department-head/leave") @PreAuthorize("hasRole('DEPARTMENT_HEAD')")
public class DepartmentHeadController {
    private final DepartmentHeadService views;
    private final DepartmentHeadSigningService signing;
    public DepartmentHeadController(DepartmentHeadService views,DepartmentHeadSigningService signing) { this.views=views;this.signing=signing; }
    @ModelAttribute("administrator") boolean administrator() { return false; }
    @InitBinder("form") void bind(WebDataBinder binder) { binder.setAllowedFields("version","decision","remarks"); }
    @GetMapping public String inbox(Model model) { model.addAttribute("applications",views.inbox());return "department-head/inbox"; }
    @GetMapping("/{id}") public String detail(@PathVariable UUID id,Model model) {
        review(id,model);var form=new HeadActionForm();form.setVersion(views.get(id).getVersion());model.addAttribute("form",form);
        return "department-head/detail";
    }
    @PostMapping("/{id}/sign") public String prepare(@PathVariable UUID id,@Valid @ModelAttribute("form") HeadActionForm form,
            BindingResult errors,Model model,jakarta.servlet.http.HttpServletResponse response) {
        review(id,model);
        if(errors.hasErrors()) { response.setStatus(400);return "department-head/detail"; }
        UUID token=signing.prepare(id,form);
        model.addAttribute("challenge",token);model.addAttribute("intent",signing.challenge(id,token));
        model.addAttribute("decisionLabel",form.getDecision().getLabel());return "department-head/sign";
    }
    @PostMapping(value="/{id}/commit",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public String commit(@PathVariable UUID id,@RequestParam UUID challenge,@RequestParam String currentPassword,
            @RequestParam MultipartFile signature) throws java.io.IOException {
        if(signature.getSize()>SignatureImage.LIMIT)throw new gov.lgu.hrmis.leave.FoundationValidationException("Signature exceeds 100 KB.");
        return "redirect:/department-head/leave/"+signing.commit(id,challenge,currentPassword,signature.getBytes(),signature.getContentType())+"?completed";
    }
    @GetMapping("/{id}/signature") public ResponseEntity<byte[]> signature(@PathVariable UUID id) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).body(views.signature(id));
    }
    private void review(UUID id,Model model) {
        model.addAttribute("leaveApplication",views.get(id));model.addAttribute("facts",views.facts(id));
        model.addAttribute("preview",views.preview(id));model.addAttribute("events",views.events(id));
        model.addAttribute("decisions",HeadDecision.values());
    }
}
