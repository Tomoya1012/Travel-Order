package gov.lgu.hrmis.leave.application;

import java.util.UUID;
import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Controller @RequestMapping("/hr-certification/leave")
public class HrCertificationController {
    private final HrCertificationService views;private final HrCertificationSigningService signing;private final com.fasterxml.jackson.databind.ObjectMapper json;
    public HrCertificationController(HrCertificationService views,HrCertificationSigningService signing,com.fasterxml.jackson.databind.ObjectMapper json){this.views=views;this.signing=signing;this.json=json;}
    @ModelAttribute("administrator") boolean administrator(){return false;}
    @GetMapping public String inbox(Model m){m.addAttribute("applications",views.inbox());return "hr-certification/inbox";}
    @GetMapping("/{id}") public String detail(@PathVariable UUID id,Model m){review(id,m);return "hr-certification/detail";}
    @PostMapping("/{id}/sign") public String prepare(@PathVariable UUID id,@RequestParam long version,Model m){
        UUID token=signing.prepare(id,version);review(id,m);m.addAttribute("challenge",token);
        var intent=signing.challenge(id,token);
        try{m.addAttribute("finalReview",json.readValue(intent.get("calculation").toString(),HrCertificationService.FinalReview.class));}
        catch(java.io.IOException e){throw new IllegalStateException(e);}return "hr-certification/sign";
    }
    @PostMapping(value="/{id}/finalize",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public String finalizeApplication(@PathVariable UUID id,@RequestParam UUID challenge,@RequestParam String currentPassword,@RequestParam MultipartFile signature)throws java.io.IOException {
        if(signature.getSize()>SignatureImage.LIMIT)throw new gov.lgu.hrmis.leave.FoundationValidationException("Signature exceeds 100 KB.");
        return "redirect:/hr-certification/leave/"+signing.commit(id,challenge,currentPassword,signature.getBytes(),signature.getContentType())+"?finalized";
    }
    @GetMapping("/{id}/signature") public ResponseEntity<byte[]> signature(@PathVariable UUID id){return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).body(views.signature(id));}
    private void review(UUID id,Model m){
        var a=views.get(id);m.addAttribute("leaveApplication",a);m.addAttribute("certification",views.certification(id));m.addAttribute("events",views.events(id));
        m.addAttribute("authorityDecision",views.approval(id));
        if(a.getStatus()==ApplicationStatus.FINALIZED){
            try{m.addAttribute("certifiedReview",json.readValue(views.certification(id).get("calculation").toString(),HrCertificationService.FinalReview.class));}
            catch(java.io.IOException e){throw new IllegalStateException(e);}
        }
        if(a.getStatus()==ApplicationStatus.PENDING_HR_CERTIFICATION)m.addAttribute("finalReview",views.preview(id));
    }
}
