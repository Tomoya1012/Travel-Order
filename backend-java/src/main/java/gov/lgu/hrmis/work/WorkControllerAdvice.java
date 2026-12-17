package gov.lgu.hrmis.work;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@ControllerAdvice(basePackages={"gov.lgu.hrmis.work","gov.lgu.hrmis.leave.calculation"})
public class WorkControllerAdvice {
    @ModelAttribute("administrator")
    boolean administrator(Authentication a) { return a!=null&&a.getAuthorities().stream().anyMatch(r->r.getAuthority().equals("ROLE_SYSTEM_ADMIN")); }
}
