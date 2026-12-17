package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.identity.authority.AuthorityView;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;

/** Only configured own-office heads bypass recommendation; no title-text inference. */
@Component
class SubmissionRouting {
    private final SigningAuthorityRepository authorities;
    private final UserRoleRepository roles;
    private final LeaveOwner owner;
    private final Clock clock;
    SubmissionRouting(SigningAuthorityRepository authorities,UserRoleRepository roles,LeaveOwner owner,Clock clock){
        this.authorities=authorities;this.roles=roles;this.owner=owner;this.clock=clock;
    }
    record Route(AuthorityView target,AuthorityView ownHead) {
        boolean direct(){return ownHead!=null;}
        String stage(){return direct()?"APPROVING_AUTHORITY":"DEPARTMENT_HEAD";}
    }
    Route resolve(){
        var applicant=owner.current();
        if(hasRole(applicant.getId(),RoleCode.MAYOR))
            throw new FoundationValidationException("Employee leave intake is not enabled for this account.");
        UUID department=applicant.getEmployee().getDepartment().getId();
        var heads=authorities.findActiveByTypeAndDepartment(AuthorityType.DEPARTMENT_HEAD,department,LocalDate.now(clock));
        if(heads.size()!=1)throw new FoundationValidationException("Configure one active Department Head for your own office.");
        var head=heads.getFirst();eligible(head);
        if(!head.getUser().getId().equals(applicant.getId()))return new Route(AuthorityView.from(head),null);
        var mayors=authorities.findActiveByTypeAndDepartment(AuthorityType.MAYOR,department,LocalDate.now(clock));
        if(mayors.isEmpty())mayors=authorities.findActiveByTypeAndDepartment(AuthorityType.MAYOR,null,LocalDate.now(clock));
        if(mayors.size()!=1)throw new FoundationValidationException("Department Head own leave requires one configured Mayor. No alternate authority is inferred.");
        var mayor=mayors.getFirst();eligible(mayor);
        if(mayor.getUser().getId().equals(applicant.getId()))throw new FoundationValidationException("Self-approval is not permitted.");
        return new Route(AuthorityView.from(mayor),AuthorityView.from(head));
    }
    private boolean hasRole(UUID id,RoleCode role){return roles.findAllByUser_Id(id).stream().anyMatch(r->r.getRole().getCode()==role);}
    private void eligible(SigningAuthority assignment){
        var u=assignment.getUser();
        if(!u.isEnabled()||u.isAccountLocked()||u.isPasswordChangeRequired()||!hasRole(u.getId(),RoleCode.valueOf(assignment.getAuthorityType().name())))
            throw new FoundationValidationException("The configured signing authority account is unavailable. Contact HR/System Admin.");
    }
}
