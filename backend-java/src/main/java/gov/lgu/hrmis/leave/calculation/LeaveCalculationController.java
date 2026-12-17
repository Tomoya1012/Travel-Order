package gov.lgu.hrmis.leave.calculation;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.account.LeaveCreditService;
import gov.lgu.hrmis.work.schedule.ScheduleAssignmentService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
@Controller @RequestMapping("/leave-calculations") @PreAuthorize("hasRole('HR')")
public class LeaveCalculationController {
    private final LeaveCalculationService service;
    private final ScheduleAssignmentService assignments;
    private final LeaveCreditService credits;
    public LeaveCalculationController(LeaveCalculationService service,ScheduleAssignmentService assignments,LeaveCreditService credits) {
        this.service=service;this.assignments=assignments;this.credits=credits;
    }
    @InitBinder("form") void fields(WebDataBinder b) {
        b.setAllowedFields("employeeId","leaveTypeId","startDate","endDate","policyVersion","eligibilityConfirmed","ordinaryCalendarConfirmed","calendarVerified",
            "partialDate","fraction","minutes","basis","qualifyingMonths","serviceDays","daysPresent","lwopDays","verified","tableIIIConfirmed","sourceReference");
    }
    @GetMapping("/deduction") String deduction(Model m) { m.addAttribute("form",new DeductionPreviewForm());return deductionForm(m); }
    @PostMapping("/deduction") String deduction(@Valid @ModelAttribute("form") DeductionPreviewForm f,BindingResult errors,Model m,HttpServletResponse response) {
        if(errors.hasErrors()) { response.setStatus(400);return deductionForm(m); }
        Map<LocalDate,PartialDay> partials=new LinkedHashMap<>();
        if(f.getPartialDate()!=null) partials.put(f.getPartialDate(),new PartialDay(f.getFraction(),f.getMinutes()));
        else if(f.getFraction()!=null||f.getMinutes()!=null) throw new FoundationValidationException("Choose the date for the partial-day detail.");
        m.addAttribute("result",service.deduction(f.getEmployeeId(),f.getLeaveTypeId(),f.getStartDate(),f.getEndDate(),partials,
            new DeductionContext(f.isEligibilityConfirmed(),f.isOrdinaryCalendarConfirmed(),f.isCalendarVerified()),f.getPolicyVersion()));
        return deductionForm(m);
    }
    @GetMapping("/accrual") String accrual(Model m) { m.addAttribute("form",new AccrualPreviewForm());return accrualForm(m); }
    @PostMapping("/accrual") String accrual(@Valid @ModelAttribute("form") AccrualPreviewForm f,BindingResult errors,Model m,HttpServletResponse response) {
        if(errors.hasErrors()) { response.setStatus(400);return accrualForm(m); }
        var facts=new VerifiedServiceFacts(f.getStartDate(),f.getEndDate(),f.getBasis(),f.getQualifyingMonths(),f.getServiceDays(),f.getDaysPresent(),f.getLwopDays(),
            f.isVerified(),f.isEligibilityConfirmed(),f.isTableIIIConfirmed(),f.getSourceReference());
        m.addAttribute("result",service.accrual(f.getEmployeeId(),facts,f.getPolicyVersion()));return accrualForm(m);
    }
    private String deductionForm(Model m) {
        m.addAttribute("employees",assignments.employees());m.addAttribute("types",credits.typeOptions().stream().filter(t->Set.of("VL","SL").contains(t.code())).toList());return "calculations/deduction";
    }
    private String accrualForm(Model m) { m.addAttribute("employees",assignments.employees());m.addAttribute("bases",ServiceBasis.values());return "calculations/accrual"; }
}
