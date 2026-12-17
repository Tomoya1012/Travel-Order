package gov.lgu.hrmis.work.calendar;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
@Controller @RequestMapping("/official-calendar") @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class OfficialCalendarController {
    private final OfficialCalendarService service;
    public OfficialCalendarController(OfficialCalendarService service) { this.service=service; }
    @InitBinder("form") void fields(WebDataBinder b) { b.setAllowedFields("date","name","type","scope","active","announcedOn","sourceReference","remarks","version"); }
    @ModelAttribute("types") CalendarDayType[] types() { return CalendarDayType.values(); }
    @ModelAttribute("scopes") CalendarScope[] scopes() { return CalendarScope.values(); }
    @GetMapping String list(Model m) { m.addAttribute("calendar",service.list());return "work/calendar"; }
    @GetMapping("/new") String create(Model m) { m.addAttribute("form",new CalendarDayForm());return "work/calendar-form"; }
    @GetMapping("/{id}/edit") String edit(@PathVariable UUID id,Model m) {
        var a=service.get(id);var f=new CalendarDayForm();f.setDate(a.date());f.setName(a.name());f.setType(a.type());f.setScope(a.scope());
        f.setActive(a.active());f.setAnnouncedOn(a.announcedOn());f.setSourceReference(a.sourceReference());f.setRemarks(a.remarks());f.setVersion(a.version());
        m.addAttribute("form",f);m.addAttribute("recordId",id);return "work/calendar-form";
    }
    @PostMapping({"/new","/{id}/edit"}) String save(@PathVariable(required=false) UUID id,@Valid @ModelAttribute("form") CalendarDayForm f,
            BindingResult errors,Model m,HttpServletResponse response) {
        if(errors.hasErrors()) { m.addAttribute("recordId",id);response.setStatus(400);return "work/calendar-form"; }
        service.save(id,f);return "redirect:/official-calendar";
    }
}
