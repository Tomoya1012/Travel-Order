package gov.lgu.hrmis.leave.application;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class PendingLeaveIssuesController {
    private final PendingLeaveIssuesService issues;
    @org.springframework.beans.factory.annotation.Autowired private LeaveIntakeAvailability availability;
    public PendingLeaveIssuesController(PendingLeaveIssuesService issues){this.issues=issues;}
    @GetMapping("/leave-operations/issues") public String list(Model model){model.addAttribute("issues",issues.list());model.addAttribute("administrator",false);return "applications/pending-issues";}
    @GetMapping("/leave-operations/intake") public String intake(Model model){model.addAttribute("configuration",availability.configuration());model.addAttribute("administrator",false);return "applications/intake-configuration";}
}
