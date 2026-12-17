package gov.lgu.hrmis.leave.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.calculation.*;
import gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import gov.lgu.hrmis.security.FoundationActor;
import gov.lgu.hrmis.work.calculation.WorkDateClassification;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service @PreAuthorize("hasRole('HR')") @Transactional(isolation=Isolation.SERIALIZABLE)
public class HrCertificationService {
    @org.springframework.beans.factory.annotation.Autowired private SupportingDocumentEvidence supporting;
    @org.springframework.beans.factory.annotation.Autowired private LeaveAbsenceConflicts absenceConflicts;
    private final FoundationActor actor;
    private final LeaveApplicationRepository applications;
    private final JdbcTemplate jdbc;
    private final LeaveCalculationService calculator;
    private final IntakeReadinessService readiness;
    private final ObjectMapper json;
    private final Clock clock;
    public HrCertificationService(FoundationActor actor,LeaveApplicationRepository applications,JdbcTemplate jdbc,
            LeaveCalculationService calculator,IntakeReadinessService readiness,ObjectMapper json,Clock clock) {
        this.actor=actor;this.applications=applications;this.jdbc=jdbc;this.calculator=calculator;this.readiness=readiness;this.json=json;this.clock=clock;
    }
    public List<Map<String,Object>> inbox() {
        UUID user=actor.require(RoleCode.HR);var today=LocalDate.now(clock);
        return jdbc.queryForList("""
            SELECT a.id,a.reference,a.first_name_snapshot,a.last_name_snapshot,a.leave_name_snapshot,a.start_date,a.end_date
            FROM leave_applications a JOIN leave_application_routes r ON r.application_id=a.id AND r.revision=a.revision
            JOIN signing_authorities s ON s.id=r.authority_assignment_id AND s.user_id=r.approver_id
             AND s.version=r.authority_version AND s.authority_type='HR_CERTIFIER' AND s.active
            WHERE a.status='PENDING_HR_CERTIFICATION' AND r.stage='HR_CERTIFICATION' AND r.approver_id=?
             AND s.effective_from<=? AND (s.effective_to IS NULL OR s.effective_to>=?) ORDER BY a.submitted_at,a.id
            """,user,today,today);
    }
    public LeaveApplication get(UUID id) {
        UUID user=actor.require(RoleCode.HR);
        var a=applications.findById(id).orElseThrow(HrCertificationService::missing);
        var route=route(a,user);
        if(a.status!=ApplicationStatus.PENDING_HR_CERTIFICATION&&a.status!=ApplicationStatus.FINALIZED)throw missing();
        if(a.status==ApplicationStatus.PENDING_HR_CERTIFICATION)eligible(route);
        return a;
    }
    Map<String,Object> route(LeaveApplication a,UUID user) {
        var rows=jdbc.queryForList("SELECT * FROM leave_application_routes WHERE application_id=? AND revision=? AND stage='HR_CERTIFICATION' AND authority_type='HR_CERTIFIER' AND approver_id=?",a.getId(),a.revision,user);
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    void eligible(Map<String,Object> r) {
        var today=LocalDate.now(clock);
        if(jdbc.queryForObject("""
            SELECT count(*) FROM signing_authorities WHERE id=? AND user_id=? AND version=? AND authority_type='HR_CERTIFIER'
             AND active AND effective_from<=? AND (effective_to IS NULL OR effective_to>=?)
            """,Long.class,r.get("authority_assignment_id"),r.get("approver_id"),r.get("authority_version"),today,today)!=1)
            throw new AccessDeniedException("The routed HR assignment changed or expired. Contact the administrator.");
    }
    public FinalReview preview(UUID id) { return calculate(get(id)); }
    /** Read-only operational review for HR, including applications with broken routes. */
    public List<String> operatorBlockers(UUID id){
        actor.require(RoleCode.HR);
        var a=applications.findById(id).orElseThrow(HrCertificationService::missing);
        if(a.status!=ApplicationStatus.PENDING_HR_CERTIFICATION)throw missing();
        return calculate(a).blockers();
    }
    FinalReview calculate(LeaveApplication a) {
        var blockers=new ArrayList<String>();
        blockers.addAll(supporting.blockers(a,true));
        if(absenceConflicts.exists(a.employeeId,a.getId(),a.startDate,a.endDate))blockers.add(LeaveAbsenceConflicts.MESSAGE);
        var decision=WorkflowHistory.decision(jdbc,a.getId(),a.revision);
        if(decision==null||!"APPROVE".equals(decision.get("action")))throw new FoundationValidationException("An approving-authority approval is required.");
        boolean derived="HR_DERIVED".equals(decision.get("allocation_mode"));
        if(!derived&&(((BigDecimal)decision.get("days_without_pay")).signum()!=0||decision.get("other_particulars")!=null))
            blockers.add("Unpaid or other approval particulars require an approved HR policy before finalization.");
        if(a.startDate==null||a.endDate==null||a.leaveTypeId==null||a.salarySnapshot==null)
            throw new FoundationValidationException("Required submitted facts are missing.");
        UUID clearance=readiness.applicable(a.employeeId,a.startDate,a.endDate);
        if(clearance==null)blockers.add("HR must renew eligibility, holiday treatment and calendar coverage verification.");
        var partials=a.partialDate==null?Map.<LocalDate,PartialDay>of():Map.of(a.partialDate,new PartialDay(a.partialFraction,null));
        var deduction=calculator.deduction(a.employeeId,a.leaveTypeId,a.startDate,a.endDate,partials,
            new DeductionContext(clearance!=null,clearance!=null,clearance!=null),CscPolicy1999.VERSION);
        if(CalculationContinuity.changed(json,a,deduction.calculation()))blockers.add(CalculationContinuity.CHANGED);
        if(!deduction.calculation().complete()||deduction.projectedBalance()==null)blockers.add("Final calculation or verified leave account is incomplete.");
        if(deduction.calculation().chargeableUnits()==null||deduction.calculation().chargeableUnits().signum()<=0)
            blockers.add("A positive supported final charge is required.");
        if(!derived&&deduction.projectedBalance()!=null&&deduction.projectedBalance().signum()<0)blockers.add("Legacy paid approval has insufficient credits. A new policy must not rewrite an existing signed allocation.");
        BigDecimal days=BigDecimal.ZERO;
        for(var day:deduction.calculation().perDateBreakdown())if(day.classification()==WorkDateClassification.WORKING_DAY)
            days=days.add(day.date().equals(a.partialDate)?a.partialFraction:BigDecimal.ONE);
        if(!derived&&days.compareTo((BigDecimal)decision.get("days_with_pay"))!=0)
            blockers.add("Current working days differ from the approved paid allocation. A revised approval policy is required.");
        CertifiedPayAllocation allocation=null;
        var charge=deduction.calculation().chargeableUnits();
        if(derived&&charge!=null&&charge.signum()>0&&deduction.balance()!=null&&deduction.balance().currentBalance()!=null){
            allocation=CertifiedPayAllocation.derive(charge,deduction.balance().currentBalance());
            deduction=new DeductionPreview(deduction.employeeId(),deduction.employeeLabel(),deduction.leaveType(),deduction.balance(),deduction.calculation(),allocation.balanceAfter(),deduction.warnings());
        }
        return new FinalReview(deduction,clearance,List.copyOf(blockers),prospective(a,allocation==null?charge:allocation.deduction()),allocation);
    }
    public record FinalReview(DeductionPreview deduction,UUID clearanceId,List<String> blockers,Form6ProspectiveReview form6,CertifiedPayAllocation allocation) { public boolean ready(){return blockers.isEmpty();} }
    private Form6ProspectiveReview prospective(LeaveApplication a,BigDecimal charge){
        if(!supporting.schemaAvailable())return null;
        var balances=new LinkedHashMap<String,Form6ProspectiveReview.Balance>();
        for(var code:List.of("VL","SL")){
            var rows=jdbc.queryForList("""
                SELECT ac.id,(SELECT sum(CASE WHEN transaction_type IN ('DEDUCTION','ADJUSTMENT_DEBIT') THEN -amount ELSE amount END)
                FROM leave_transactions WHERE leave_account_id=ac.id AND effective_date<=?) balance
                FROM leave_accounts ac JOIN leave_types t ON t.id=ac.leave_type_id
                WHERE ac.employee_id=? AND t.code=? AND ac.opening_as_of<=?
                """,LocalDate.now(clock),a.employeeId,code,LocalDate.now(clock));
            BigDecimal before=rows.isEmpty()?null:(BigDecimal)rows.getFirst().get("balance");
            BigDecimal used=before==null?null:code.equals(a.leaveCodeSnapshot)?charge:BigDecimal.ZERO;
            balances.put(code,new Form6ProspectiveReview.Balance(rows.isEmpty()?null:(UUID)rows.getFirst().get("id"),before,used,before==null||used==null?null:before.subtract(used)));
        }
        var agency=jdbc.queryForList("SELECT agency_name FROM form6_agency_configuration WHERE id=1",String.class);
        return new Form6ProspectiveReview(agency.isEmpty()?null:agency.getFirst(),a.leaveCodeSnapshot,balances);
    }
    String snapshot(FinalReview review) {
        try{return json.writeValueAsString(review);}catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    public Map<String,Object> certification(UUID id) {get(id);return WorkflowHistory.certification(jdbc,id);}
    public Map<String,Object> approval(UUID id) {var a=get(id);return WorkflowHistory.decision(jdbc,id,a.revision);}
    public List<Map<String,Object>> events(UUID id) {get(id);return WorkflowHistory.events(jdbc,id);}
    public byte[] signature(UUID id) {
        get(id);var rows=jdbc.query("SELECT png FROM leave_hr_certifications WHERE application_id=?",(r,n)->r.getBytes(1),id);
        if(rows.isEmpty())throw missing();return rows.getFirst();
    }
    static MasterDataNotFoundException missing(){return new MasterDataNotFoundException("Application not found.");}
}
