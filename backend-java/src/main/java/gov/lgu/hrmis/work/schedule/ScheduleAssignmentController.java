package gov.lgu.hrmis.work.schedule;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
@Controller @RequestMapping("/schedule-assignments") @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class ScheduleAssignmentController {
    private final ScheduleAssignmentService service;
    private final WorkScheduleService schedules;
    public ScheduleAssignmentController(ScheduleAssignmentService service,WorkScheduleService schedules) { this.service=service;this.schedules=schedules; }
    @InitBinder("form") void fields(WebDataBinder b) { b.setAllowedFields("employeeId","scheduleId","effectiveFrom","effectiveTo","active","version"); }
    @GetMapping String list(Model m) { m.addAttribute("assignments",service.list());return "work/assignments"; }
    @GetMapping("/new") String create(Model m) { m.addAttribute("form",new ScheduleAssignmentForm());return form(m); }
    @GetMapping("/{id}/edit") String edit(@PathVariable UUID id,Model m) {
        var a=service.get(id);var f=new ScheduleAssignmentForm();f.setEmployeeId(a.employeeId());f.setScheduleId(a.scheduleId());
        f.setEffectiveFrom(a.effectiveFrom());f.setEffectiveTo(a.effectiveTo());f.setActive(a.active());f.setVersion(a.version());
        m.addAttribute("form",f);m.addAttribute("recordId",id);return form(m);
    }
    @PostMapping({"/new","/{id}/edit"}) String save(@PathVariable(required=false) UUID id,@Valid @ModelAttribute("form") ScheduleAssignmentForm f,
            BindingResult errors,Model m,HttpServletResponse response) {
        if(errors.hasErrors()) { m.addAttribute("recordId",id);response.setStatus(400);return form(m); }
        service.save(id,f);return "redirect:/schedule-assignments";
    }
    private String form(Model m) { m.addAttribute("employees",service.employees());m.addAttribute("schedules",schedules.list());return "work/assignment-form"; }
}
