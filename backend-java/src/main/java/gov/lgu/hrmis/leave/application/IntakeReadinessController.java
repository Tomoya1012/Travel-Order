package gov.lgu.hrmis.leave.application;
import java.util.UUID; import java.time.LocalDate;
import org.springframework.stereotype.Controller; import org.springframework.ui.Model; import org.springframework.web.bind.annotation.*;
import org.springframework.format.annotation.DateTimeFormat; import org.springframework.security.access.prepost.PreAuthorize;
@Controller @RequestMapping("/leave-intake-readiness") @PreAuthorize("hasRole('HR')")
public class IntakeReadinessController {
 private final IntakeReadinessService service; private final gov.lgu.hrmis.work.schedule.ScheduleAssignmentService assignments;
 public IntakeReadinessController(IntakeReadinessService service,gov.lgu.hrmis.work.schedule.ScheduleAssignmentService assignments){this.service=service;this.assignments=assignments;}
 @GetMapping String list(Model m){m.addAttribute("administrator",false);m.addAttribute("records",service.list());m.addAttribute("employees",assignments.employees());return "applications/readiness";}
 @PostMapping String verify(@RequestParam UUID employeeId,@RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate start,
 @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate end,@RequestParam String reference,@RequestParam(defaultValue="false") boolean confirmed){
 service.verify(employeeId,start,end,reference,confirmed);return "redirect:/leave-intake-readiness";
 }
 @PostMapping("/{id}/revoke") String revoke(@PathVariable UUID id){service.revoke(id);return "redirect:/leave-intake-readiness";}
}
