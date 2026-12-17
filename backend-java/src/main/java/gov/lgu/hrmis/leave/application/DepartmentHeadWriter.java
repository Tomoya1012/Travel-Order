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
@Service @PreAuthorize("hasRole('DEPARTMENT_HEAD')")
@Transactional(isolation=Isolation.SERIALIZABLE)
class DepartmentHeadWriter {
    private final FoundationActor actor;
    private final DepartmentHeadService views;
    private final LeaveApplicationRepository applications;
    private final SigningAuthorityRepository authorities;
    private final UserRoleRepository roles;
    private final UserAccountRepository accounts;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final Validator validator;
    private final Clock clock;

    DepartmentHeadWriter(FoundationActor actor,DepartmentHeadService views,LeaveApplicationRepository applications,
            SigningAuthorityRepository authorities,UserRoleRepository roles,UserAccountRepository accounts,
            JdbcTemplate jdbc,AuditService audit,Validator validator,Clock clock) {
        this.actor=actor;this.views=views;this.applications=applications;this.authorities=authorities;this.roles=roles;
        this.accounts=accounts;this.jdbc=jdbc;this.audit=audit;this.validator=validator;this.clock=clock;
    }
    public UUID prepare(UUID id,HeadActionForm form) {
        UUID user=actor.require(RoleCode.DEPARTMENT_HEAD);
        var a=applications.lockById(id).orElseThrow(DepartmentHeadService::missing);
        views.route(id,a.revision,user);
        if(form==null)throw new FoundationValidationException("Select a recommendation.");
        var errors=validator.validate(form);
        if(!errors.isEmpty())throw new jakarta.validation.ConstraintViolationException(errors);
        pending(a,form.getVersion());
        String remarks=form.getRemarks()==null?null:form.getRemarks().strip();
        if(form.getDecision()!=HeadDecision.FOR_APPROVAL && (remarks==null||remarks.isBlank()))
            throw new FoundationValidationException("Explain the correction or recommendation for disapproval.");
        UUID token=UUID.randomUUID();var now=clock.instant();
        jdbc.update("""
            INSERT INTO leave_head_challenges(id,application_id,revision,application_version,actor_id,credentials_version,
             action,remarks,created_at,expires_at) VALUES(?,?,?,?,?,?,?,?,?,?)
            """,token,id,a.revision,a.version,user,accounts.findById(user).orElseThrow().getCredentialsVersion(),
            form.getDecision().name(),remarks,Timestamp.from(now),Timestamp.from(now.plusSeconds(600)));
        return token;
    }
    public Map<String,Object> challenge(UUID id,UUID token) {
        var a=views.get(id);
        UUID user=actor.require(RoleCode.DEPARTMENT_HEAD);
        var rows=jdbc.queryForList("SELECT * FROM leave_head_challenges WHERE id=? AND application_id=? AND actor_id=? AND revision=?",token,id,user,a.revision);
        if(rows.size()!=1)throw new FoundationValidationException("Start a fresh signing action.");
        return rows.getFirst();
    }
    public UUID commit(UUID id,UUID token,AccountPrincipal confirmed,SignatureImage.Validated image) {
        // Read routing candidates before acquiring account locks, matching administration's account -> authority order.
        var initial=applications.findById(id).orElseThrow(DepartmentHeadService::missing);
        views.route(id,initial.revision,confirmed.getUserId());
        var rows=jdbc.queryForList("SELECT * FROM leave_head_challenges WHERE id=? AND application_id=? AND actor_id=?",token,id,confirmed.getUserId());
        if(rows.size()!=1)throw new FoundationValidationException("Start a fresh signing action.");
        var c=rows.getFirst();
        HeadDecision decision=HeadDecision.valueOf((String)c.get("action"));
        SigningAuthority candidate=decision==HeadDecision.RETURN_FOR_CORRECTION?null:resolve(initial.departmentIdSnapshot);
        UUID user=candidate==null?actor.require(RoleCode.DEPARTMENT_HEAD):actor.require(RoleCode.DEPARTMENT_HEAD,candidate.getUser().getId());
        var account=accounts.findById(user).orElseThrow();
        if(!user.equals(confirmed.getUserId())||account.getCredentialsVersion()!=confirmed.getCredentialsVersion()
                ||((Number)c.get("credentials_version")).longValue()!=account.getCredentialsVersion())
            throw new AccessDeniedException("Your account changed. Sign in again.");
        var a=applications.lockById(id).orElseThrow(DepartmentHeadService::missing);
        var oldRoute=views.route(id,a.revision,user);
        pending(a,((Number)c.get("application_version")).longValue());
        var now=clock.instant();
        if(((Number)c.get("revision")).intValue()!=a.revision || !((Timestamp)c.get("expires_at")).toInstant().isAfter(now))
            throw new MasterDataConflictException("Signing session expired or submission changed. Review and sign again.");
        if(candidate!=null) {
            authorities.lockById(candidate.getId()).orElseThrow();
            // V7's guard is updated by every assignment insert/update, including ordinary SQL.
            // A shared lock detects a stale snapshot and prevents a new competing authority until commit.
            jdbc.queryForObject("SELECT revision FROM signing_authority_guard WHERE id=1 FOR SHARE",Long.class);
            var resolved=resolve(a.departmentIdSnapshot);
            if(!resolved.getId().equals(candidate.getId())||resolved.getVersion()!=candidate.getVersion())
                throw new MasterDataConflictException("Approving authority changed. Review and sign again.");
            if(candidate.getUser().getId().equals(user)||candidate.getUser().getId().equals(a.createdBy))
                throw new FoundationValidationException("Self-routing requires an HR-confirmed alternate authority.");
        }
        UUID actionId=UUID.randomUUID();String remarks=(String)c.get("remarks");
        jdbc.update("""
            INSERT INTO leave_head_actions(id,application_id,revision,challenge_id,route_id,actor_id,action,remarks,signed_at,png,sha256,width,height)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,actionId,id,a.revision,token,oldRoute.get("id"),user,decision.name(),remarks,Timestamp.from(now),
            image.png(),image.hash(),SignatureImage.WIDTH,SignatureImage.HEIGHT);
        event(a,user,decision.event(),"DEPARTMENT_HEAD",remarks,actionId,(UUID)oldRoute.get("id"),now);
        if(candidate!=null) {
            UUID routeId=UUID.randomUUID();
            jdbc.update("""
                INSERT INTO leave_application_routes(id,application_id,revision,authority_assignment_id,approver_id,
                 department_id,approver_name,authority_version,routed_at,stage,authority_type) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """,routeId,id,a.revision,candidate.getId(),candidate.getUser().getId(),a.departmentIdSnapshot,
                candidate.getUser().getUsername(),candidate.getVersion(),Timestamp.from(now),"APPROVING_AUTHORITY",candidate.getAuthorityType().name());
            event(a,user,"ROUTED_TO_APPROVING_AUTHORITY","APPROVING_AUTHORITY",null,actionId,routeId,now);
            a.status=ApplicationStatus.PENDING_APPROVING_AUTHORITY;
        } else a.status=ApplicationStatus.RETURNED_FOR_CORRECTION;
        applications.saveAndFlush(a);
        audit.record(user,"LEAVE_APPLICATION",id,"DEPARTMENT_HEAD_SIGNED",null,
            Map.of("actionId",actionId,"revision",a.revision,"sha256",image.hash()));
        return id;
    }
    private void event(LeaveApplication a,UUID user,String action,String stage,String remarks,UUID signature,UUID route,Instant now) {
        jdbc.update("""
            INSERT INTO leave_application_events(application_id,revision,actor_id,occurred_at,action,stage,remarks,head_action_id,route_id)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,a.getId(),a.revision,user,Timestamp.from(now),action,stage,remarks,signature,route);
        audit.record(user,"LEAVE_APPLICATION",a.getId(),action,null,Map.of("reference",a.reference,"revision",a.revision,"routeId",route));
    }
    /** Preserve existing per-type scoped/fallback semantics; never infer priority between Mayor and Vice Mayor. */
    private SigningAuthority resolve(UUID department) {
        var candidates=new ArrayList<SigningAuthority>();
        for(var type:List.of(AuthorityType.MAYOR,AuthorityType.VICE_MAYOR)) {
            var scoped=authorities.findActiveByTypeAndDepartment(type,department,LocalDate.now(clock));
            candidates.addAll(scoped.isEmpty()?authorities.findActiveByTypeAndDepartment(type,null,LocalDate.now(clock)):scoped);
        }
        if(candidates.size()!=1)throw new FoundationValidationException("HR/System Admin must configure one unambiguous Mayor or Vice Mayor route for this department.");
        var value=candidates.getFirst();var user=value.getUser();
        if(!user.isEnabled()||user.isAccountLocked()||user.isPasswordChangeRequired()
            ||roles.findAllByUser_Id(user.getId()).stream().noneMatch(r->r.getRole().getCode().name().equals(value.getAuthorityType().name())))
            throw new FoundationValidationException("The configured approving authority account is unavailable. Contact HR/System Admin.");
        return value;
    }
    private void pending(LeaveApplication a,long version) {
        if(a.status!=ApplicationStatus.PENDING_DEPARTMENT_HEAD||a.version!=version)
            throw new MasterDataConflictException("Application already processed or changed. Reload before acting.");
    }
}
