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
@Controller @RequestMapping("/work-schedules") @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class WorkScheduleController {
    private final WorkScheduleService service;
    public WorkScheduleController(WorkScheduleService service) { this.service=service; }
    @InitBinder("form") void fields(WebDataBinder b) {
        b.setAutoGrowCollectionLimit(7);
        b.setAllowedFields("code","name","description","kind","approvalReference","active","version","days[*].dayOfWeek","days[*].workingMinutes","days[*].startTime","days[*].endTime");
    }
    @ModelAttribute("kinds") ScheduleKind[] kinds() { return ScheduleKind.values(); }
    @GetMapping String list(Model m) { m.addAttribute("schedules",service.list());return "work/schedules"; }
    @GetMapping("/new") String create(Model m) { m.addAttribute("form",new ScheduleForm());return "work/schedule-form"; }
    @GetMapping("/{id}/edit") String edit(@PathVariable UUID id,Model m) {
        var s=service.get(id);var f=new ScheduleForm();f.setCode(s.code());f.setName(s.name());f.setDescription(s.description());f.setKind(s.kind());
        f.setApprovalReference(s.approvalReference());f.setActive(s.active());f.setVersion(s.version());
        for(var row:s.days()) { var d=f.getDays().get(row.dayOfWeek()-1);d.setWorkingMinutes(row.workingMinutes());d.setStartTime(row.startTime());d.setEndTime(row.endTime()); }
        m.addAttribute("form",f);m.addAttribute("recordId",id);m.addAttribute("assigned",s.assigned());return "work/schedule-form";
    }
    @PostMapping({"/new","/{id}/edit"}) String save(@PathVariable(required=false) UUID id,@Valid @ModelAttribute("form") ScheduleForm f,
            BindingResult errors,Model m,HttpServletResponse response) {
        if(errors.hasErrors()) { m.addAttribute("recordId",id);response.setStatus(400);return "work/schedule-form"; }
        service.save(id,f);return "redirect:/work-schedules";
    }
}
