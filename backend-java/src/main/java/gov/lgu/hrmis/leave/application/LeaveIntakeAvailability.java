package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.security.FoundationActor;
import gov.lgu.hrmis.identity.entity.RoleCode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;

/** Availability is derived from existing verified configuration, never from an invented authority policy. */
@Service @Transactional(readOnly=true)
public class LeaveIntakeAvailability {
    public static final int MAX_CALENDAR_DAYS=29;
    private final JdbcTemplate jdbc; private final LeaveOwner owner; private final Clock clock;
    private final IntakeReadinessService readiness; private final FoundationActor actor;
    private final gov.lgu.hrmis.work.calculation.WorkingTimeEngine work;
    private final gov.lgu.hrmis.leave.calculation.CscDeductionCalculator calculator;
    public LeaveIntakeAvailability(JdbcTemplate jdbc,LeaveOwner owner,Clock clock,IntakeReadinessService readiness,FoundationActor actor,gov.lgu.hrmis.work.calculation.WorkingTimeEngine work,gov.lgu.hrmis.leave.calculation.CscDeductionCalculator calculator){this.jdbc=jdbc;this.owner=owner;this.clock=clock;this.readiness=readiness;this.actor=actor;this.work=work;this.calculator=calculator;}
    public record Window(LocalDate from,LocalDate through){}
    public record Configuration(UUID account,String employee,List<String> problems){}
    private List<Map<String,Object>> assignments(String type,UUID department){
        var local=assigned(type,department);return local.isEmpty()&&!type.equals("DEPARTMENT_HEAD")?assigned(type,null):local;
    }
    private List<Map<String,Object>> assigned(String type,UUID department){
        return jdbc.queryForList("""
            SELECT s.user_id,u.enabled,u.account_locked,u.password_change_required,
             EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=u.id
              AND r.code=CASE WHEN s.authority_type='HR_CERTIFIER' THEN 'HR' ELSE s.authority_type END) eligible_role
            FROM signing_authorities s JOIN user_accounts u ON u.id=s.user_id
            WHERE s.authority_type=? AND s.department_id IS NOT DISTINCT FROM ? AND s.active
             AND s.effective_from<=? AND (s.effective_to IS NULL OR s.effective_to>=?)
            """,type,department,LocalDate.now(clock),LocalDate.now(clock));
    }
    private UUID officer(List<Map<String,Object>> rows,String label,List<String> problems){
        if(rows.size()!=1){problems.add("Configure exactly one effective "+label+" assignment for this office.");return null;}
        var r=rows.getFirst();
        if(!Boolean.TRUE.equals(r.get("enabled"))||Boolean.TRUE.equals(r.get("account_locked"))||Boolean.TRUE.equals(r.get("password_change_required"))||!Boolean.TRUE.equals(r.get("eligible_role")))
            problems.add("Restore the configured "+label+" account's access, role and password readiness.");
        return (UUID)r.get("user_id");
    }
    List<String> routingProblems(UUID account,UUID department){
        var problems=new ArrayList<String>();
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.code='MAYOR')",Boolean.class,account))){
            problems.add("Mayor-own-leave is hidden: no superior-authority workflow is configured. An approved authority policy and its workflow are required before enabling intake.");return problems;
        }
        UUID head=officer(assignments("DEPARTMENT_HEAD",department),"Department Head",problems);
        var executives=new ArrayList<>(assignments("MAYOR",department));
        if(!account.equals(head))executives.addAll(assignments("VICE_MAYOR",department));
        UUID executive=officer(executives,account.equals(head)?"Mayor":"Mayor or Vice Mayor",problems);
        UUID hr=officer(assignments("HR_CERTIFIER",department),"HR certifier",problems);
        if(account.equals(executive)||account.equals(hr)||(executive!=null&&executive.equals(hr))||(head!=null&&!account.equals(head)&&head.equals(executive)))
            problems.add("Assign distinct eligible officers; the applicant cannot approve or certify their own leave.");
        return List.copyOf(problems);
    }
    @PreAuthorize("hasRole('EMPLOYEE')")
    public void requireRouting(){var u=owner.current();var problems=routingProblems(u.getId(),u.getEmployee().getDepartment().getId());if(!problems.isEmpty())throw new FoundationValidationException("Leave intake configuration changed. No signing action was created.");}
    @PreAuthorize("hasRole('EMPLOYEE')")
    public List<Window> windows(){
        return windowsFor(owner.current().getEmployee().getId());
    }
    private List<Window> windowsFor(UUID employee){
        var result=new ArrayList<Window>();
        for(var r:jdbc.queryForList("SELECT valid_from,valid_to FROM leave_intake_clearances WHERE employee_id=? AND active ORDER BY valid_from,valid_to",employee)){
            var from=((java.sql.Date)r.get("valid_from")).toLocalDate();var through=((java.sql.Date)r.get("valid_to")).toLocalDate();
            if(readiness.applicable(employee,from,through)==null)continue;
            var calculation=calculator.calculate(gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999.VERSION,
                work.calculate(employee,from,through),Map.of(),new gov.lgu.hrmis.leave.calculation.DeductionContext(true,true,true));
            if(calculation.complete())result.add(new Window(from,through));
        }
        return List.copyOf(result);
    }
    @PreAuthorize("hasRole('EMPLOYEE')")
    public boolean canCreate(){
        var u=owner.current();var e=u.getEmployee();
        return routingProblems(u.getId(),e.getDepartment().getId()).isEmpty()&&e.getSalary()!=null&&!windows().isEmpty()
            &&Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM employee_schedule_assignments WHERE employee_id=? AND active)",Boolean.class,e.getId()));
    }
    @PreAuthorize("hasRole('EMPLOYEE')")
    public void requireCreate(){if(!canCreate())throw new org.springframework.security.access.AccessDeniedException("New leave intake is not enabled for this account.");}
    @PreAuthorize("hasRole('EMPLOYEE')")
    public void validateDates(ApplicationForm form){
        if(form.getStartDate()==null||form.getEndDate()==null)return;
        long days=ChronoUnit.DAYS.between(form.getStartDate(),form.getEndDate())+1;
        if(days<1||days>MAX_CALENDAR_DAYS)throw new FoundationValidationException("Choose dates within the offered range of 1–29 calendar days.");
        if(windows().stream().noneMatch(w->!form.getStartDate().isBefore(w.from())&&!form.getEndDate().isAfter(w.through())))
            throw new FoundationValidationException("Choose dates within an available verified period.");
        if(form.getLeaveTypeId()!=null&&!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM leave_accounts WHERE employee_id=? AND leave_type_id=? AND opening_as_of<=?)",Boolean.class,owner.current().getEmployee().getId(),form.getLeaveTypeId(),form.getStartDate())))
            throw new FoundationValidationException("Choose dates on or after the verified opening date shown for this leave type.");
    }
    @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')") @Transactional
    public List<Configuration> configuration(){
        actor.requireAny(RoleCode.HR,RoleCode.SYSTEM_ADMIN);var result=new ArrayList<Configuration>();
        for(var r:jdbc.queryForList("SELECT u.id,e.id employee_id,e.employee_no,e.department_id,e.salary FROM user_accounts u JOIN employees e ON e.id=u.employee_id WHERE e.active AND u.enabled")){
            var problems=new ArrayList<>(routingProblems((UUID)r.get("id"),(UUID)r.get("department_id")));
            if(r.get("salary")==null)problems.add("Complete the employee salary for Form 6.");
            for(String code:List.of("VL","SL"))if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM leave_accounts a JOIN leave_types t ON t.id=a.leave_type_id WHERE a.employee_id=? AND t.code=? AND t.active AND t.credit_based AND a.opening_as_of<=?)",Boolean.class,r.get("employee_id"),code,LocalDate.now(clock))))problems.add(code+" is hidden until its active credit-based type and verified opening account are configured.");
            if(windowsFor((UUID)r.get("employee_id")).isEmpty())problems.add("Verify an intake period with current calendar evidence and complete effective schedule coverage.");
            if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM employee_schedule_assignments WHERE employee_id=? AND active)",Boolean.class,r.get("employee_id"))))problems.add("Assign a verified work schedule.");
            result.add(new Configuration((UUID)r.get("id"),(String)r.get("employee_no"),List.copyOf(problems)));
        }
        return List.copyOf(result);
    }
}
