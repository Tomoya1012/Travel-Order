package gov.lgu.hrmis.identity.authority;
import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.organization.department.DepartmentRepository;
import gov.lgu.hrmis.security.FoundationActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
@Service @Validated @Transactional(readOnly=true) @PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class SigningAuthorityService {
    private final SigningAuthorityRepository authorities;
    private final UserAccountRepository users;
    private final UserRoleRepository roles;
    private final DepartmentRepository departments;
    private final FoundationActor actor;
    private final AuditService audit;
    @org.springframework.beans.factory.annotation.Autowired private gov.lgu.hrmis.leave.application.LeaveOwner leaveOwner;
    private final java.time.Clock clock;
    public SigningAuthorityService(SigningAuthorityRepository authorities,UserAccountRepository users,UserRoleRepository roles,
            DepartmentRepository departments,FoundationActor actor,AuditService audit,java.time.Clock clock) {
        this.authorities=authorities;this.users=users;this.roles=roles;this.departments=departments;this.actor=actor;this.audit=audit;
        this.clock=clock;
    }
    public List<AuthorityView> list() {
        return authorities.findAll().stream().map(AuthorityView::from).sorted(Comparator.comparing(AuthorityView::effectiveFrom).reversed().thenComparing(AuthorityView::id)).toList();
    }
    public AuthorityView get(@NotNull UUID id) { return AuthorityView.from(authorities.findById(id).orElseThrow(()->new MasterDataNotFoundException("Authority not found."))); }
    @Transactional
    public UUID save(UUID id,@NotNull @Valid AuthorityForm form) {
        UUID actorId=actor.require(RoleCode.SYSTEM_ADMIN,form.getUserId());
        if (form.getEffectiveTo()!=null && form.getEffectiveTo().isBefore(form.getEffectiveFrom())) throw new FoundationValidationException("End date cannot precede start date.");
        if (form.getAuthorityType()==AuthorityType.DEPARTMENT_HEAD && form.getDepartmentId()==null) throw new FoundationValidationException("Department Head requires a department.");
        var user=users.findById(form.getUserId()).orElseThrow(()->new FoundationValidationException("Select an existing account."));
        var department=form.getDepartmentId()==null?null:departments.findForEmployeeAssignment(form.getDepartmentId()).orElseThrow(()->new FoundationValidationException("Select an existing department."));
        var value=id==null?new SigningAuthority(form.getAuthorityType(),user,department,form.getEffectiveFrom(),form.getEffectiveTo()):
            authorities.lockById(id).orElseThrow(()->new MasterDataNotFoundException("Authority not found."));
        var before=id==null?null:snapshot(value);
        if (id!=null && (form.getVersion()==null || form.getVersion()!=value.getVersion())) throw new MasterDataConflictException("Assignment changed. Reload before saving.");
        // Ending or correcting historical records remains possible after a user loses their role.
        boolean prospective=form.isActive() && (form.getEffectiveTo()==null || !form.getEffectiveTo().isBefore(LocalDate.now(clock)));
        if (prospective && (!user.isEnabled() || user.isAccountLocked() || !hasRole(user.getId(),form.getAuthorityType()))) {
            throw new FoundationValidationException("An active assignment requires an enabled, unlocked account with the matching authority role.");
        }
        if (prospective && department!=null && !department.isActive()) throw new FoundationValidationException("Select an active department.");
        value.revise(form.getAuthorityType(),user,department,form.getEffectiveFrom(),form.getEffectiveTo(),form.isActive());
        authorities.saveAndFlush(value);
        audit.record(actorId,"SIGNING_AUTHORITY",value.getId(),id==null?"CREATED":"SIGNING_AUTHORITY_CHANGED",before,snapshot(value));
        return value.getId();
    }
    /** Scoped assignment takes precedence over LGU-wide; an ineligible scoped assignee fails closed. */
    @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
    public Optional<AuthorityView> resolve(@NotNull AuthorityType type,UUID departmentId,@NotNull LocalDate asOf) {
        if (type==AuthorityType.DEPARTMENT_HEAD && departmentId==null) return Optional.empty();
        if (departmentId!=null && !departments.existsById(departmentId)) throw new FoundationValidationException("Department not found.");
        var candidates=authorities.findActiveByTypeAndDepartment(type,departmentId,asOf);
        if (candidates.isEmpty() && departmentId!=null && type!=AuthorityType.DEPARTMENT_HEAD) {
            candidates=authorities.findActiveByTypeAndDepartment(type,null,asOf);
        }
        if (candidates.size()>1) throw new MasterDataConflictException("Ambiguous signing authority configuration.");
        return candidates.stream().filter(a->a.getUser().isEnabled()&&!a.getUser().isAccountLocked()&&hasRole(a.getUser().getId(),type))
            .findFirst().map(AuthorityView::from);
    }
    /** Narrow own-department route lookup; the existing arbitrary-scope resolve API remains HR/Admin-only. */
    @PreAuthorize("hasRole('EMPLOYEE')")
    public Optional<AuthorityView> resolveOwnDepartmentHead() {
        var user=leaveOwner.current();
        return resolve(AuthorityType.DEPARTMENT_HEAD,user.getEmployee().getDepartment().getId(),LocalDate.now(clock));
    }
    private boolean hasRole(UUID userId,AuthorityType type) {
        RoleCode required=type==AuthorityType.HR_CERTIFIER?RoleCode.HR:RoleCode.valueOf(type.name());
        return roles.findAllByUser_Id(userId).stream().anyMatch(r->r.getRole().getCode()==required);
    }
    private Map<String,Object> snapshot(SigningAuthority a) {
        var m=new LinkedHashMap<String,Object>();m.put("type",a.getAuthorityType().name());m.put("userId",a.getUser().getId());
        m.put("departmentId",a.getDepartment()==null?null:a.getDepartment().getId());m.put("effectiveFrom",a.getEffectiveFrom().toString());
        m.put("effectiveTo",a.getEffectiveTo()==null?null:a.getEffectiveTo().toString());m.put("active",a.isActive());m.put("version",a.getVersion());return m;
    }
}
