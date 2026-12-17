package gov.lgu.hrmis.api;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.application.Form6DocumentService;
import gov.lgu.hrmis.leave.application.ApplicationSigningService;
import gov.lgu.hrmis.leave.application.ApprovingAuthorityService;
import gov.lgu.hrmis.leave.application.ApprovingAuthoritySigningService;
import gov.lgu.hrmis.leave.application.AuthorityDecision;
import gov.lgu.hrmis.leave.application.AuthorityDecisionForm;
import gov.lgu.hrmis.leave.application.DepartmentHeadSigningService;
import gov.lgu.hrmis.leave.application.HeadActionForm;
import gov.lgu.hrmis.leave.application.HeadDecision;
import gov.lgu.hrmis.leave.application.HrCertificationSigningService;
import gov.lgu.hrmis.security.AccountPrincipal;
import gov.lgu.hrmis.security.FoundationActor;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Base64;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/v1/applications")
public class LeaveApplicationApiController {
    private final JdbcTemplate jdbc;
    private final UserAccountRepository accounts;
    private final FoundationActor actor;
    private final AuditService audit;
    private final Clock clock;
    private final Form6DocumentService form6;
    private final ApplicationSigningService applicantSigning;
    private final DepartmentHeadSigningService headSigning;
    private final HrCertificationSigningService hrSigning;
    private final ApprovingAuthoritySigningService authoritySigning;
    private final ApprovingAuthorityService authorityViews;

    public LeaveApplicationApiController(JdbcTemplate jdbc,UserAccountRepository accounts,FoundationActor actor,AuditService audit,Clock clock,
            Form6DocumentService form6,ApplicationSigningService applicantSigning,DepartmentHeadSigningService headSigning,
            HrCertificationSigningService hrSigning,ApprovingAuthoritySigningService authoritySigning,ApprovingAuthorityService authorityViews){
        this.jdbc=jdbc;this.accounts=accounts;this.actor=actor;this.audit=audit;this.clock=clock;this.form6=form6;
        this.applicantSigning=applicantSigning;this.headSigning=headSigning;this.hrSigning=hrSigning;
        this.authoritySigning=authoritySigning;this.authorityViews=authorityViews;
    }

    @PostMapping
    @Transactional
    @PreAuthorize("hasAnyRole('EMPLOYEE','HR','SYSTEM_ADMIN')")
    public Map<String,Object> create(@RequestBody ApplicationBody body) {
        UUID user=currentUser();UUID ownEmployee=employee(user);UUID owner=body.employeeId()==null?ownEmployee:body.employeeId();
        if(owner==null)throw new FoundationValidationException("This account must be linked to an employee before filing.");
        boolean fileForOther=!owner.equals(ownEmployee);
        if(fileForOther&&!role("HR")&&!role("SYSTEM_ADMIN"))throw new AccessDeniedException("You can create only your own application.");
        if(body.leaveTypeCode()==null||!java.util.Set.of("VL","SL","WL").contains(body.leaveTypeCode()))throw new FoundationValidationException("Choose an active leave type.");
        if(body.startDate()==null||body.endDate()==null||body.endDate().isBefore(body.startDate()))throw new FoundationValidationException("Supply a valid inclusive date range.");
        if(body.workingDays()==null||body.workingDays().signum()<=0||body.workingDays().scale()>3)throw new FoundationValidationException("Working days must be positive and have at most three decimal places.");
        if(body.leaveTypeCode().equals("WL")){
            if(body.startDate().isBefore(LocalDate.of(2026,1,1)))throw new FoundationValidationException("Wellness Leave is available starting 2026-01-01.");
            if(body.workingDays().compareTo(new BigDecimal("3.000"))>0)throw new FoundationValidationException("Wellness Leave allows at most three consecutive working days.");
            if(body.startDate().isBefore(LocalDate.now(clock).plusDays(5))&&!body.emergencyFiling())throw new FoundationValidationException("Wellness Leave should be filed five days in advance unless this is an emergency.");
            String status=jdbc.queryForObject("SELECT employment_status FROM employees WHERE id=?",String.class,owner);
            if("JOB_ORDER".equals(status)||"COS".equals(status))throw new FoundationValidationException("Wellness Leave for JO/COS employees requires a verified contract rule.");
            BigDecimal used=jdbc.queryForObject("SELECT coalesce(sum(a.working_days),0) FROM leave_applications a LEFT JOIN leave_application_cancellations c ON c.application_id=a.id WHERE a.employee_id=? AND a.leave_type_id=(SELECT id FROM leave_types WHERE code='WL') AND a.start_date>=? AND a.start_date<? AND a.status IN ('PENDING_DEPARTMENT_HEAD','PENDING_APPROVING_AUTHORITY','PENDING_HR_CERTIFICATION','FINALIZED') AND c.application_id IS NULL",BigDecimal.class,owner,LocalDate.of(body.startDate().getYear(),1,1),LocalDate.of(body.startDate().getYear()+1,1,1));
            if(used.add(body.workingDays()).compareTo(new BigDecimal("5.000"))>0)throw new FoundationValidationException("Wellness Leave is limited to five working days per calendar year.");
        }
        UUID type=jdbc.queryForObject("SELECT id FROM leave_types WHERE code=? AND active",UUID.class,body.leaveTypeCode());
        UUID id=UUID.randomUUID();String reference="LA-"+id.toString().replace("-","").toUpperCase(java.util.Locale.ROOT);
        String detail=body.leaveTypeCode().equals("VL")?"WITHIN_PHILIPPINES":body.leaveTypeCode().equals("SL")?"OUT_PATIENT":null;
        String purpose=body.purpose()==null?"":body.purpose().strip();
        String illness=body.leaveTypeCode().equals("SL")||body.leaveTypeCode().equals("WL")?body.confidentialRemarks():null;
        if(body.leaveTypeCode().equals("VL")&&purpose.length()>500||!body.leaveTypeCode().equals("VL")&&purpose.length()>1000||body.confidentialRemarks()!=null&&body.confidentialRemarks().length()>1000)throw new FoundationValidationException("Leave details exceed the supported Form 6 field length.");
        String location=body.leaveTypeCode().equals("VL")?purpose:null;
        String remarks=body.leaveTypeCode().equals("WL")||body.leaveTypeCode().equals("SL")?purpose:null;
        jdbc.update("INSERT INTO leave_applications(id,reference,employee_id,created_by,status,leave_type_id,start_date,end_date,detail_kind,location,illness,remarks,commutation,working_days,created_at,updated_at) VALUES(?,?,?,?,'DRAFT',?,?,?,?,?,?,?,'NOT_REQUESTED',?,?,?)",
                id,reference,owner,user,type,body.startDate(),body.endDate(),detail,location,illness,remarks,body.workingDays().setScale(3,java.math.RoundingMode.HALF_UP),java.sql.Timestamp.from(clock.instant()),java.sql.Timestamp.from(clock.instant()));
        audit.record(user,"LEAVE_APPLICATION",id,"DRAFT_CREATED",null,Map.of("reference",reference,"leaveTypeCode",body.leaveTypeCode()));
        return jdbc.queryForObject("SELECT a.id,a.version,a.employee_id,coalesce(a.first_name_snapshot,e.first_name) first_name,coalesce(a.last_name_snapshot,e.last_name) last_name,lt.code leave_code,lt.name leave_name,a.start_date,a.end_date,a.working_days,a.status,a.illness,a.location,a.remarks,a.created_at FROM leave_applications a JOIN employees e ON e.id=a.employee_id JOIN leave_types lt ON lt.id=a.leave_type_id WHERE a.id=?",(rs,n)->{
            Map<String,Object> m=new LinkedHashMap<>();m.put("id",rs.getObject("id"));m.put("version",rs.getLong("version"));m.put("employee_id",rs.getObject("employee_id"));m.put("employee_name",rs.getString("first_name")+" "+rs.getString("last_name"));m.put("leave_type_code",rs.getString("leave_code"));m.put("leave_type_name",rs.getString("leave_name"));m.put("start_date",rs.getDate("start_date").toLocalDate());m.put("end_date",rs.getDate("end_date").toLocalDate());m.put("working_days",decimal(rs.getBigDecimal("working_days")));m.put("purpose",rs.getString("location")!=null?rs.getString("location"):rs.getString("illness"));m.put("confidential_remarks",role("HR")||role("SYSTEM_ADMIN")?null:rs.getString("illness"));m.put("status","DRAFT");m.put("document_number",null);m.put("certified_balance_snapshot",null);m.put("signatory_name_snapshot",null);m.put("signatory_title_snapshot",null);m.put("cancellation_remarks",null);m.put("created_at",rs.getTimestamp("created_at").toInstant().toString());return m;
        },id);
    }

    @PostMapping("/{id}/cancel")
    @Transactional
    @PreAuthorize("hasRole('HR')")
    public Map<String,Object> cancel(@PathVariable UUID id,@RequestBody CancelBody body) {
        String remarks=body==null||body.cancellationRemarks()==null?"":body.cancellationRemarks().strip();if(remarks.isBlank()||remarks.length()>1000)throw new FoundationValidationException("Cancellation remarks are required (1 to 1000 characters).");
        UUID user=actor.require(RoleCode.HR);
        Map<String,Object> finalization=jdbc.query("SELECT a.status,h.transaction_id,t.leave_account_id,t.amount,t.effective_date FROM leave_applications a JOIN leave_hr_certifications h ON h.application_id=a.id JOIN leave_transactions t ON t.id=h.transaction_id WHERE a.id=? FOR UPDATE OF a",rs->rs.next()?Map.of("status",rs.getString(1),"transaction",rs.getObject(2,UUID.class),"account",rs.getObject(3,UUID.class),"amount",rs.getBigDecimal(4),"date",rs.getDate(5).toLocalDate()):null,id);
        if(finalization==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Finalized application was not found.");
        if(!"FINALIZED".equals(finalization.get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Only an approved application can be cancelled.");
        if(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM leave_application_cancellations WHERE application_id=?)",Boolean.class,id))throw new ResponseStatusException(HttpStatus.CONFLICT,"Application is already cancelled.");
        UUID account=(UUID)finalization.get("account"),original=(UUID)finalization.get("transaction");
        jdbc.queryForObject("SELECT a.id FROM leave_accounts a JOIN leave_account_posting_guards g ON g.leave_account_id=a.id WHERE a.id=? FOR UPDATE OF a,g",UUID.class,account);
        UUID reversal=UUID.randomUUID();LocalDate today=LocalDate.now(clock);
        jdbc.update("INSERT INTO leave_transactions(id,leave_account_id,transaction_type,amount,effective_date,source,reference,created_by,remarks,compensates_id) VALUES(?,?,'ADJUSTMENT_CREDIT',?,?,'APP_CANCELLATION',?,?,?,?)",reversal,account,finalization.get("amount"),today,id.toString(),user,remarks,original);
        jdbc.update("INSERT INTO leave_application_cancellations(application_id,actor_id,cancelled_at,remarks,reversal_transaction_id) VALUES(?,?,?,?,?)",id,user,java.sql.Timestamp.from(clock.instant()),remarks,reversal);
        audit.record(user,"LEAVE_APPLICATION",id,"APPROVED_ORDER_CANCELLED",null,Map.of("remarks",remarks,"reversalTransactionId",reversal,"originalTransactionId",original));
        Map<String,Object> result=new LinkedHashMap<>();result.put("id",id);result.put("status","CANCELLED");result.put("cancellation_remarks",remarks);return result;
    }

    @PostMapping("/{id}/signing-authority")
    @PreAuthorize("hasAnyRole('MAYOR','VICE_MAYOR')")
    public Map<String,Object> signingAuthority(@PathVariable UUID id,@RequestBody(required=false) SigningAuthorityBody body) {
        var application=authorityViews.get(id);
        if(application.getStatus()!=gov.lgu.hrmis.leave.application.ApplicationStatus.PENDING_APPROVING_AUTHORITY)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Signing authority is available only for an application awaiting approval.");
        UUID user=currentUser();
        Map<String,Object> route=jdbc.query("SELECT r.authority_type,r.approver_name,coalesce(nullif(trim(concat_ws(' ',e.first_name,e.middle_name,e.last_name,e.suffix)),''),r.approver_name) AS signatory_name FROM leave_application_routes r LEFT JOIN user_accounts u ON u.id=r.approver_id LEFT JOIN employees e ON e.id=u.employee_id WHERE r.application_id=? AND r.revision=? AND r.stage='APPROVING_AUTHORITY' AND r.approver_id=?",rs->rs.next()?Map.of("type",rs.getString("authority_type"),"name",rs.getString("signatory_name")):null,id,application.getRevision(),user);
        if(route==null)throw new AccessDeniedException("Application is outside your assigned approval route.");
        String type=(String)route.get("type");
        if(body!=null&&body.signatory_type()!=null&&!body.signatory_type().equals(type))throw new FoundationValidationException("The signing authority is fixed by the effective routed assignment.");
        if(body!=null&&body.custom_name()!=null&&!body.custom_name().isBlank())throw new FoundationValidationException("Custom signatory names are not supported by the configured Java signing workflow.");
        return Map.of("signatory_type",type,"signatory_name",route.get("name"));
    }

    @PostMapping("/{id}/{action}/challenge")
    @PreAuthorize("isAuthenticated()")
    public ActionChallenge prepareAction(@PathVariable UUID id,@PathVariable String action,@Valid @RequestBody PrepareActionBody body) {
        if("submit".equals(action)) {
            var review=applicantSigning.prepareReview(id,body.version());
            return new ActionChallenge(review.challenge(),null,review.preview(),review.facts());
        }
        if("certify".equals(action)) {
            UUID challenge=hrSigning.prepare(id,body.version());
            hrSigning.challenge(id,challenge);
            return new ActionChallenge(challenge,Map.of("decision","HR_CERTIFICATION"),null,null);
        }
        if("recommend".equals(action)||"disapprove".equals(action)&&role("DEPARTMENT_HEAD")) {
            HeadActionForm form=new HeadActionForm();form.setVersion(body.version());
            form.setDecision("recommend".equals(action)?HeadDecision.FOR_APPROVAL:HeadDecision.FOR_DISAPPROVAL);form.setRemarks(body.remarks());
            UUID challenge=headSigning.prepare(id,form);
            headSigning.challenge(id,challenge);
            return new ActionChallenge(challenge,Map.of("decision",form.getDecision().name(),"remarks",form.getRemarks()==null?"":form.getRemarks()),null,null);
        }
        if("approve".equals(action)||"disapprove".equals(action)) {
            AuthorityDecisionForm form=new AuthorityDecisionForm();form.setVersion(body.version());
            form.setDecision("approve".equals(action)?AuthorityDecision.APPROVE:AuthorityDecision.DISAPPROVE);form.setRemarks(body.remarks());
            UUID challenge=authoritySigning.prepare(id,form);
            authoritySigning.challenge(id,challenge);
            return new ActionChallenge(challenge,Map.of("decision",form.getDecision().name(),"remarks",form.getRemarks()==null?"":form.getRemarks()),null,null);
        }
        throw new FoundationValidationException("Unsupported signed application action.");
    }

    @PostMapping("/{id}/{action}")
    @PreAuthorize("isAuthenticated()")
    public ActionResult action(@PathVariable UUID id,@PathVariable String action,@Valid @RequestBody CommitActionBody body) {
        UUID challenge=parseChallenge(body.challenge());byte[] signature=decodeSignature(body.signature_png_base64());String password=body.password_confirmation();
        if("submit".equals(action))applicantSigning.submit(id,challenge,password,signature,"image/png");
        else if("certify".equals(action))hrSigning.commit(id,challenge,password,signature,"image/png");
        else if("recommend".equals(action)||"disapprove".equals(action)&&role("DEPARTMENT_HEAD"))headSigning.commit(id,challenge,password,signature,"image/png");
        else if("approve".equals(action)||"disapprove".equals(action))authoritySigning.commit(id,challenge,password,signature,"image/png");
        else throw new FoundationValidationException("Unsupported signed application action.");
        String status=jdbc.queryForObject("SELECT status FROM leave_applications WHERE id=?",String.class,id);
        return new ActionResult(id,wireStatus(status));
    }

    private UUID currentUser(){var auth=SecurityContextHolder.getContext().getAuthentication();if(auth==null||!(auth.getPrincipal() instanceof AccountPrincipal p))throw new AccessDeniedException("Sign in again.");return p.getUserId();}
    private UUID employee(UUID user){return accounts.findById(user).map(a->a.getEmployee()==null?null:a.getEmployee().getId()).orElse(null);}
    private boolean role(String name){return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_"+name));}
    private static String decimal(BigDecimal v){return v==null?"0.000":v.setScale(3,java.math.RoundingMode.HALF_UP).toPlainString();}
    private static UUID parseChallenge(String value){try{return UUID.fromString(value);}catch(RuntimeException invalid){throw new FoundationValidationException("Start a fresh signing session.");}}
    private static byte[] decodeSignature(String value){
        if(value==null||value.isBlank()||value.length()>136536)throw new FoundationValidationException("Draw a PNG signature no larger than 100 KB.");
        try{return Base64.getDecoder().decode(value);}catch(IllegalArgumentException invalid){throw new FoundationValidationException("Signature image must be base64-encoded PNG data.");}
    }
    private static String wireStatus(String status){return switch(status){case "PENDING_DEPARTMENT_HEAD"->"SUBMITTED";case "PENDING_APPROVING_AUTHORITY"->"RECOMMENDED";case "PENDING_HR_CERTIFICATION"->"HR_CERTIFIED";case "FINALIZED"->"APPROVED";default->status;};}
    public record ApplicationBody(UUID employee_id,String leave_type_code,LocalDate start_date,LocalDate end_date,BigDecimal working_days,String purpose,String confidential_remarks,String attachment_ref,boolean emergency_filing){
        public UUID employeeId(){return employee_id;}public String leaveTypeCode(){return leave_type_code;}public LocalDate startDate(){return start_date;}public LocalDate endDate(){return end_date;}public BigDecimal workingDays(){return working_days;}public String purpose(){return purpose;}public String confidentialRemarks(){return confidential_remarks;}public boolean emergencyFiling(){return emergency_filing;}
    }
    public record CancelBody(String cancellation_remarks){public String cancellationRemarks(){return cancellation_remarks;}}
    public record PrepareActionBody(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.PositiveOrZero Long version,String remarks){}
    public record CommitActionBody(@jakarta.validation.constraints.NotBlank String challenge,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=128) String password_confirmation,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=136536) String signature_png_base64){}
    public record SigningAuthorityBody(String signatory_type,String custom_name){}
    public record ActionChallenge(UUID challenge,Object intent,Object preview,Object facts){}
    public record ActionResult(UUID id,String status){}
}
