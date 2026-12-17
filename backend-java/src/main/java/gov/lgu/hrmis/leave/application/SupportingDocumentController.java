package gov.lgu.hrmis.leave.application;

import java.util.UUID;
import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Controller
public class SupportingDocumentController {
    private final SupportingDocumentService documents;private final LeaveApplicationService employee;private final HrCertificationService hr;
    SupportingDocumentController(SupportingDocumentService documents,LeaveApplicationService employee,HrCertificationService hr){this.documents=documents;this.employee=employee;this.hr=hr;}
    @GetMapping("/my/leave/{id}/documents") public String employee(@PathVariable UUID id,Model m){return page(id,false,m);}
    @GetMapping("/hr-certification/leave/{id}/documents") public String hr(@PathVariable UUID id,Model m){return page(id,true,m);}
    private String page(UUID id,boolean hrAccess,Model m){
        m.addAttribute("administrator",false);m.addAttribute("hrAccess",hrAccess);m.addAttribute("leaveApplication",hrAccess?hr.get(id):employee.get(id));
        m.addAttribute("documents",documents.list(id,hrAccess));m.addAttribute("requirements",documents.requirements(id,hrAccess));m.addAttribute("requestId",UUID.randomUUID());
        m.addAttribute("categories",SupportingDocumentEvidence.Category.values());m.addAttribute("base",(hrAccess?"/hr-certification/leave/":"/my/leave/")+id);return "applications/documents";
    }
    @PostMapping("/my/leave/{id}/documents") public String upload(@PathVariable UUID id,@RequestParam UUID requestId,@RequestParam long version,@RequestParam String category,
        @RequestParam(required=false) UUID supersedes,@RequestParam MultipartFile file)throws java.io.IOException {
        if(file.getSize()>SupportingFile.LIMIT)throw new gov.lgu.hrmis.leave.FoundationValidationException("Supporting file exceeds 2 MiB.");
        documents.upload(id,requestId,version,category,supersedes,file.getBytes(),file.getOriginalFilename(),file.getContentType());return "redirect:/my/leave/"+id+"/documents";
    }
    @PostMapping("/hr-certification/leave/{id}/documents/{document}/review") public String review(@PathVariable UUID id,@PathVariable UUID document,@RequestParam String decision,@RequestParam String remarks){documents.review(id,document,decision,remarks);return "redirect:/hr-certification/leave/"+id+"/documents";}
    @GetMapping("/my/leave/{id}/documents/{document}") public ResponseEntity<byte[]> employeeDownload(@PathVariable UUID id,@PathVariable UUID document){return download(id,document,false);}
    @GetMapping("/hr-certification/leave/{id}/documents/{document}") public ResponseEntity<byte[]> hrDownload(@PathVariable UUID id,@PathVariable UUID document){return download(id,document,true);}
    private ResponseEntity<byte[]> download(UUID id,UUID document,boolean hrAccess){var d=documents.download(id,document,hrAccess);return ResponseEntity.ok().contentType(MediaType.parseMediaType(d.mime())).cacheControl(CacheControl.noStore())
        .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(d.filename(),java.nio.charset.StandardCharsets.UTF_8).build().toString()).header("X-Content-Type-Options","nosniff").body(d.content());}
}
