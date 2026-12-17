package gov.lgu.hrmis.leave.application;

import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller @RequestMapping("/hr-form6-configuration")
public class Form6ConfigurationController {
    private final Form6ConfigurationService configuration;
    Form6ConfigurationController(Form6ConfigurationService configuration){this.configuration=configuration;}
    @GetMapping public String page(Model m){m.addAttribute("administrator",false);m.addAttribute("agency",configuration.agency());m.addAttribute("authorities",configuration.authorities());m.addAttribute("candidates",configuration.candidates());return "hr-certification/form6-configuration";}
    @PostMapping("/agency") public String agency(@RequestParam String name,@RequestParam String reference,@RequestParam(defaultValue="false") boolean verified){configuration.saveAgency(name,reference,verified);return "redirect:/hr-form6-configuration";}
    @PostMapping("/authority") public String authority(@RequestParam UUID account,@RequestParam String name,@RequestParam String title,@RequestParam String reference,@RequestParam(defaultValue="false") boolean verified){configuration.saveAuthority(account,name,title,reference,verified);return "redirect:/hr-form6-configuration";}
}
