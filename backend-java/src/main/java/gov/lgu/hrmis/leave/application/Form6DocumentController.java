package gov.lgu.hrmis.leave.application;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@RequestMapping({"/my/leave/{id}/form6","/hr-certification/leave/{id}/form6"})
public class Form6DocumentController {
    private final Form6DocumentService documents;
    public Form6DocumentController(Form6DocumentService documents){this.documents=documents;}
    private boolean hr(HttpServletRequest request){
        return String.valueOf(request.getAttribute(org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)).startsWith("/hr-certification/");
    }
    private String base(UUID id,boolean hr){return (hr?"/hr-certification/leave/":"/my/leave/")+id;}
    @GetMapping public String view(@PathVariable UUID id,HttpServletRequest request,HttpServletResponse response,Model model) {
        boolean hr=hr(request);model.addAttribute("document",documents.find(id,hr).orElse(null));
        model.addAttribute("base",base(id,hr));model.addAttribute("administrator",false);
        response.setHeader("Cache-Control","no-store");return "applications/form6";
    }
    @PostMapping public String generate(@PathVariable UUID id,HttpServletRequest request) {
        boolean hr=hr(request);documents.generate(id,hr);return "redirect:"+base(id,hr)+"/form6";
    }
    @GetMapping("/pdf") public ResponseEntity<byte[]> pdf(@PathVariable UUID id,HttpServletRequest request){return content(id,hr(request),false);}
    @GetMapping("/download") public ResponseEntity<byte[]> download(@PathVariable UUID id,HttpServletRequest request){return content(id,hr(request),true);}
    private ResponseEntity<byte[]> content(UUID id,boolean hr,boolean download) {
        var document=documents.read(id,hr);String filename="CSC-Form6-"+id+"-v1.pdf";
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION,(download?ContentDisposition.attachment():ContentDisposition.inline()).filename(filename).build().toString())
            .header("X-Content-SHA256",document.sha256()).body(document.content());
    }
}
