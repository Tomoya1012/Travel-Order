package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.security.*;
import jakarta.validation.Validator;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Internal writer. Password verification belongs to the separate signing facade. */
@Service @PreAuthorize("hasAnyRole('MAYOR','VICE_MAYOR')")
@Transactional(isolation=Isolation.SERIALIZABLE)
class ApprovingAuthorityWriter {
    private final FoundationActor actor;
    private final ApprovingAuthorityService views;
    private final LeaveApplicationRepository applications;
    private final SigningAuthorityRepository authorities;
    private final UserRoleRepository roles;
    private final UserAccountRepository accounts;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final Validator validator;
    private final Clock clock;

    ApprovingAuthorityWriter(FoundationActor actor,ApprovingAuthorityService views,LeaveApplicationRepository applications,
            SigningAuthorityRepository authorities,UserRoleRepository roles,UserAccountRepository accounts,
            JdbcTemplate jdbc,AuditService audit,Validator validator,Clock clock) {
        this.actor=actor;this.views=views;this.applications=applications;this.authorities=authorities;this.roles=roles;
        this.accounts=accounts;this.jdbc=jdbc;this.audit=audit;this.validator=validator;this.clock=clock;
    }
    public UUID prepare(UUID id,AuthorityDecisionForm form) {
        var read=views.get(id);var route=views.route(id,read.revision,views.principal().getUserId());
        UUID user=actor.require(RoleCode.valueOf((String)route.get("authority_type")));
        var a=applications.lockById(id).orElseThrow(ApprovingAuthorityService::missing);
        views.route(id,a.revision,user);
        if(form==null)throw new FoundationValidationException("Select a decision.");
        var errors=validator.validate(form);
        if(!errors.isEmpty())throw new jakarta.validation.ConstraintViolationException(errors);
        pending(a,form.getVersion());
        String remarks=form.getRemarks()==null?null:form.getRemarks().strip();
        if(form.getDecision()==AuthorityDecision.DISAPPROVE && (remarks==null||remarks.isBlank()))
            throw new FoundationValidationException("Give the reason for disapproval.");
        String other=form.getOtherParticulars()==null||form.getOtherParticulars().isBlank()?null:form.getOtherParticulars().strip();
        if(form.getDecision()==AuthorityDecision.APPROVE) {
            SupportedLaunchScope.requireApproval(a,form.getDaysWithoutPay(),other);
            if(form.getDaysWithPay()!=null)
                throw new FoundationValidationException("Section 7.C is derived at HR certification, not entered by the approving authority.");
        } else if(form.getDaysWithPay()!=null||form.getDaysWithoutPay()!=null||other!=null)
            throw new FoundationValidationException("Remove approval fields when disapproving.");
        UUID token=UUID.randomUUID();var now=clock.instant();
        jdbc.update("""
            INSERT INTO leave_authority_challenges(id,application_id,revision,application_version,actor_id,credentials_version,
             action,remarks,days_with_pay,days_without_pay,other_particulars,created_at,expires_at,allocation_mode) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,'HR_DERIVED')
            """,token,id,a.revision,a.version,user,accounts.findById(user).orElseThrow().getCredentialsVersion(),
            form.getDecision().name(),remarks,form.getDaysWithPay(),form.getDaysWithoutPay(),other,Timestamp.from(now),Timestamp.from(now.plusSeconds(600)));
        return token;
    }
    public Map<String,Object> challenge(UUID id,UUID token) {
        var a=views.get(id);
        UUID user=views.principal().getUserId();
        var rows=jdbc.queryForList("SELECT * FROM leave_authority_challenges WHERE id=? AND application_id=? AND actor_id=? AND revision=?",token,id,user,a.revision);
        if(rows.size()!=1)throw new FoundationValidationException("Start a fresh signing action.");
        return rows.getFirst();
    }
    public UUID commit(UUID id,UUID token,AccountPrincipal confirmed,SignatureImage.Validated image) {
        // Read routing candidates before acquiring account locks, matching administration's account -> authority order.
        var initial=applications.findById(id).orElseThrow(ApprovingAuthorityService::missing);
        var initialRoute=views.route(id,initial.revision,confirmed.getUserId());
        var rows=jdbc.queryForList("SELECT * FROM leave_authority_challenges WHERE id=? AND application_id=? AND actor_id=?",token,id,confirmed.getUserId());
        if(rows.size()!=1)throw new FoundationValidationException("Start a fresh signing action.");
        var c=rows.getFirst();
        AuthorityDecision decision=AuthorityDecision.valueOf((String)c.get("action"));
        if(!"HR_DERIVED".equals(c.get("allocation_mode")))throw new MasterDataConflictException("Start a fresh decision signing session under the HR-derived allocation policy.");
        if(decision==AuthorityDecision.APPROVE) {
            SupportedLaunchScope.requireApproval(initial,(java.math.BigDecimal)c.get("days_without_pay"),(String)c.get("other_particulars"));
            if(c.get("days_with_pay")!=null)throw new FoundationValidationException("The approving authority cannot set the pay allocation.");
        }
        pending(initial,((Number)c.get("application_version")).longValue());
        SigningAuthority candidate=decision==AuthorityDecision.DISAPPROVE?null:resolve(initial.departmentIdSnapshot);
        RoleCode required=RoleCode.valueOf((String)initialRoute.get("authority_type"));
        UUID user=candidate==null?actor.require(required):actor.require(required,candidate.getUser().getId());
        var account=accounts.findById(user).orElseThrow();
        if(!user.equals(confirmed.getUserId())||account.getCredentialsVersion()!=confirmed.getCredentialsVersion()
                ||((Number)c.get("credentials_version")).longValue()!=account.getCredentialsVersion())
            throw new AccessDeniedException("Your account changed. Sign in again.");
        var a=applications.lockById(id).orElseThrow(ApprovingAuthorityService::missing);
        var oldRoute=views.route(id,a.revision,user);
        pending(a,((Number)c.get("application_version")).longValue());
        var authorityIds=new ArrayList<UUID>();authorityIds.add((UUID)oldRoute.get("authority_assignment_id"));
        if(candidate!=null)authorityIds.add(candidate.getId());
        authorityIds.stream().distinct().sorted().forEach(key->authorities.lockById(key).orElseThrow());
        jdbc.queryForObject("SELECT revision FROM signing_authority_guard WHERE id=1 FOR SHARE",Long.class);
        var now=clock.instant();
        if(((Number)c.get("revision")).intValue()!=a.revision || !((Timestamp)c.get("expires_at")).toInstant().isAfter(now))
            throw new MasterDataConflictException("Signing session expired or submission changed. Review and sign again.");
        views.eligible(oldRoute);
        if(candidate!=null) {
            var resolved=resolve(a.departmentIdSnapshot);
            if(!resolved.getId().equals(candidate.getId())||resolved.getVersion()!=candidate.getVersion())
                throw new MasterDataConflictException("HR certifier changed. Review and sign again.");
            if(candidate.getUser().getId().equals(user)||candidate.getUser().getId().equals(a.createdBy))
                throw new FoundationValidationException("Self-routing requires an HR-confirmed alternate authority.");
        }
        UUID actionId=UUID.randomUUID();String remarks=(String)c.get("remarks");var recommendation=views.recommendation(id);
        jdbc.update("""
            INSERT INTO leave_authority_decisions(id,application_id,revision,challenge_id,route_id,head_action_id,actor_id,authority_type,action,remarks,days_with_pay,days_without_pay,other_particulars,signed_at,png,sha256,width,height,allocation_mode)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'HR_DERIVED')
            """,actionId,id,a.revision,token,oldRoute.get("id"),recommendation==null?null:recommendation.get("id"),user,oldRoute.get("authority_type"),decision.name(),remarks,c.get("days_with_pay"),c.get("days_without_pay"),c.get("other_particulars"),Timestamp.from(now),
            image.png(),image.hash(),SignatureImage.WIDTH,SignatureImage.HEIGHT);
        event(a,user,decision.event(),"APPROVING_AUTHORITY",remarks,actionId,(UUID)oldRoute.get("id"),now);
        if(candidate!=null) {
            UUID routeId=UUID.randomUUID();
            jdbc.update("""
                INSERT INTO leave_application_routes(id,application_id,revision,authority_assignment_id,approver_id,
                 department_id,approver_name,authority_version,routed_at,stage,authority_type) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """,routeId,id,a.revision,candidate.getId(),candidate.getUser().getId(),a.departmentIdSnapshot,
                candidate.getUser().getUsername(),candidate.getVersion(),Timestamp.from(now),"HR_CERTIFICATION",candidate.getAuthorityType().name());
            event(a,user,"ROUTED_TO_HR_CERTIFIER","HR_CERTIFICATION",null,actionId,routeId,now);
            a.status=ApplicationStatus.PENDING_HR_CERTIFICATION;
        } else a.status=ApplicationStatus.DISAPPROVED;
        applications.saveAndFlush(a);
        audit.record(user,"LEAVE_APPLICATION",id,"APPROVING_AUTHORITY_SIGNED",null,
            Map.of("actionId",actionId,"revision",a.revision,"sha256",image.hash()));
        return id;
    }
    private void event(LeaveApplication a,UUID user,String action,String stage,String remarks,UUID signature,UUID route,Instant now) {
        jdbc.update("""
            INSERT INTO leave_application_events(application_id,revision,actor_id,occurred_at,action,stage,remarks,authority_decision_id,route_id)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,a.getId(),a.revision,user,Timestamp.from(now),action,stage,remarks,signature,route);
        audit.record(user,"LEAVE_APPLICATION",a.getId(),action,null,Map.of("reference",a.reference,"revision",a.revision,"routeId",route));
    }
    /** Same effective-date and scoped/global HR_CERTIFIER semantics as the authority infrastructure. */
    private SigningAuthority resolve(UUID department) {
        var candidates=authorities.findActiveByTypeAndDepartment(AuthorityType.HR_CERTIFIER,department,LocalDate.now(clock));
        if(candidates.isEmpty())candidates=authorities.findActiveByTypeAndDepartment(AuthorityType.HR_CERTIFIER,null,LocalDate.now(clock));
        if(candidates.size()!=1)throw new FoundationValidationException("Configure one unambiguous effective HR certifier for this department.");
        var value=candidates.getFirst();var user=value.getUser();
        if(!user.isEnabled()||user.isAccountLocked()||user.isPasswordChangeRequired()
            ||roles.findAllByUser_Id(user.getId()).stream().noneMatch(r->r.getRole().getCode()==RoleCode.HR))
            throw new FoundationValidationException("The configured HR certifier account is ineligible.");
        return value;
    }
    private void pending(LeaveApplication a,long version) {
        if(a.status!=ApplicationStatus.PENDING_APPROVING_AUTHORITY||a.version!=version)
            throw new MasterDataConflictException("Application already processed or changed. Reload before acting.");
    }
}
