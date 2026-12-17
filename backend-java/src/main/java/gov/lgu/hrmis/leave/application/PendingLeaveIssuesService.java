package gov.lgu.hrmis.leave.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.calculation.*;
import gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999;
import gov.lgu.hrmis.security.FoundationActor;
import gov.lgu.hrmis.work.calculation.WorkingTimeEngine;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')") @Transactional(isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
public class PendingLeaveIssuesService {
    private final FoundationActor actor; private final JdbcTemplate jdbc; private final LeaveApplicationRepository applications;
    private final HrCertificationService hr; private final WorkingTimeEngine work; private final CscDeductionCalculator calculator;
    private final ObjectMapper json; private final Clock clock;
    public PendingLeaveIssuesService(FoundationActor actor,JdbcTemplate jdbc,LeaveApplicationRepository applications,HrCertificationService hr,WorkingTimeEngine work,CscDeductionCalculator calculator,ObjectMapper json,Clock clock){
        this.actor=actor;this.jdbc=jdbc;this.applications=applications;this.hr=hr;this.work=work;this.calculator=calculator;this.json=json;this.clock=clock;
    }
    public record Issue(UUID id,String reference,String status,List<String> reasons){}
    public List<Issue> list(){
        actor.requireAny(RoleCode.HR,RoleCode.SYSTEM_ADMIN);
        boolean isHr=SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_HR"));
        var ids=jdbc.queryForList("SELECT id FROM leave_applications WHERE status IN ('PENDING_DEPARTMENT_HEAD','PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION') ORDER BY submitted_at,id",UUID.class);
        var result=new ArrayList<Issue>();var today=LocalDate.now(clock);
        for(UUID id:ids){
            var a=applications.findById(id).orElseThrow();var reasons=new ArrayList<>(SupportedLaunchScope.applicantBlockers(a.detailKind,a.commutation));
            String stage=switch(a.status){case PENDING_DEPARTMENT_HEAD->"DEPARTMENT_HEAD";case PENDING_APPROVING_AUTHORITY->"APPROVING_AUTHORITY";default->"HR_CERTIFICATION";};
            var routes=jdbc.queryForList("""
                SELECT r.*,u.enabled,u.account_locked,u.password_change_required,s.active,s.version AS current_version,
                 s.effective_from,s.effective_to,s.user_id AS assigned_user,s.authority_type AS assigned_type,
                 EXISTS(SELECT 1 FROM user_roles ur JOIN roles role ON role.id=ur.role_id WHERE ur.user_id=r.approver_id
                  AND role.code=CASE WHEN r.authority_type='HR_CERTIFIER' THEN 'HR' ELSE r.authority_type END) AS has_role
                FROM leave_application_routes r JOIN user_accounts u ON u.id=r.approver_id
                JOIN signing_authorities s ON s.id=r.authority_assignment_id
                WHERE r.application_id=? AND r.revision=? AND r.stage=?
                """,id,a.revision,stage);
            if(routes.size()!=1)reasons.add("Required frozen route is missing. Administrator review is required; no automatic reassignment is available.");
            else{
                var r=routes.getFirst();
                if(!Boolean.TRUE.equals(r.get("enabled"))||Boolean.TRUE.equals(r.get("account_locked"))||Boolean.TRUE.equals(r.get("password_change_required"))||!Boolean.TRUE.equals(r.get("has_role")))
                    reasons.add("Routed officer is unavailable: account access, lockout, required password change or role needs authorized review.");
                // Head routing is frozen; later authority-assignment edits do not invalidate it.
                if(!stage.equals("DEPARTMENT_HEAD")&&(!Boolean.TRUE.equals(r.get("active"))||!r.get("authority_version").equals(r.get("current_version"))
                    ||!r.get("approver_id").equals(r.get("assigned_user"))||!r.get("authority_type").equals(r.get("assigned_type"))
                    ||((java.sql.Date)r.get("effective_from")).toLocalDate().isAfter(today)
                    ||(r.get("effective_to")!=null&&((java.sql.Date)r.get("effective_to")).toLocalDate().isBefore(today))))
                    reasons.add("Routed authority assignment changed, expired or is inactive. HR/Admin must review continuity; no reassignment policy is implemented.");
            }
            try{
                var partials=a.partialDate==null?Map.<LocalDate,PartialDay>of():Map.of(a.partialDate,new PartialDay(a.partialFraction,null));
                var current=calculator.calculate(CscPolicy1999.VERSION,work.calculate(a.employeeId,a.startDate,a.endDate),partials,new DeductionContext(true,true,true));
                if(CalculationContinuity.changed(json,a,current))reasons.add(CalculationContinuity.CHANGED);
                if(isHr&&a.status==ApplicationStatus.PENDING_HR_CERTIFICATION)reasons.addAll(hr.operatorBlockers(id));
            }catch(FoundationValidationException|gov.lgu.hrmis.organization.MasterDataNotFoundException|gov.lgu.hrmis.organization.MasterDataConflictException e){
                // Nested calculation services may mark this read-only report transaction rollback-only.
                // Accept that rollback explicitly so a configuration blocker can still be rendered.
                org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                reasons.add("Current calculation/configuration cannot be used: "+e.getMessage());
            }
            result.add(new Issue(id,a.reference,a.status.getLabel(),reasons.stream().distinct().toList()));
        }
        return List.copyOf(result);
    }
}
