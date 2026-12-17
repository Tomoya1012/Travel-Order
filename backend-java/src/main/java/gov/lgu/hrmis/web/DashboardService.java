package gov.lgu.hrmis.web;

import gov.lgu.hrmis.leave.application.*;
import java.util.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

/** Summaries use the same actor-scoped services as the destination pages. */
@Service
public class DashboardService {
    private final LeaveApplicationService employee;
    private final DepartmentHeadService head;
    private final ApprovingAuthorityService authority;
    private final HrCertificationService hr;
    private final SupportingDocumentService documents;
    private final PendingLeaveIssuesService issues;

    public DashboardService(LeaveApplicationService employee, DepartmentHeadService head,
            ApprovingAuthorityService authority, HrCertificationService hr,
            SupportingDocumentService documents, PendingLeaveIssuesService issues) {
        this.employee=employee; this.head=head; this.authority=authority;
        this.hr=hr; this.documents=documents; this.issues=issues;
    }

    public List<Card> cards(Authentication authentication) {
        Set<String> roles=new HashSet<>();
        authentication.getAuthorities().forEach(a -> roles.add(a.getAuthority()));
        List<Card> cards=new ArrayList<>();
        if (roles.contains("ROLE_EMPLOYEE")) {
            for (var balance : employee.balances()) {
                cards.add(new Card(balance.leaveCode()+" balance", balance.currentBalance()==null
                        ? "Pending" : balance.currentBalance().stripTrailingZeros().toPlainString(),
                        "Credit days · As of "+balance.balanceAsOf(), "/my/leave#balances"));
            }
            var applications=employee.list();
            count(cards,"Drafts",applications.stream().filter(a->a.getStatus()==ApplicationStatus.DRAFT).count(),"Continue an application","/my/leave");
            count(cards,"Submitted applications",applications.stream().filter(a->Set.of(ApplicationStatus.PENDING_DEPARTMENT_HEAD,
                    ApplicationStatus.PENDING_APPROVING_AUTHORITY,ApplicationStatus.PENDING_HR_CERTIFICATION).contains(a.getStatus())).count(),"Awaiting review","/my/leave");
            count(cards,"Returned applications",applications.stream().filter(a->a.getStatus()==ApplicationStatus.RETURNED_FOR_CORRECTION).count(),"Review requested corrections","/my/leave");
            count(cards,"Finalized applications",applications.stream().filter(a->a.getStatus()==ApplicationStatus.FINALIZED).count(),"History and stored Form 6","/my/leave");
        }
        if (roles.contains("ROLE_DEPARTMENT_HEAD")) count(cards,"Department review queue",head.inbox().size(),"Applications assigned to you","/department-head/leave");
        if (roles.contains("ROLE_MAYOR") || roles.contains("ROLE_VICE_MAYOR")) count(cards,"Approval queue",authority.inbox().size(),"Applications assigned to you","/approving-authority/leave");
        if (roles.contains("ROLE_HR")) {
            var queue=hr.inbox();
            count(cards,"Certification / finalization",queue.size(),"Review and certify leave","/hr-certification/leave");
            long pending=queue.stream().flatMap(a->{
                UUID id=(UUID)a.get("id");int revision=hr.get(id).getRevision();
                return documents.list(id,true).stream().filter(d->((Number)d.get("revision")).intValue()==revision);
            })
                    .filter(d->Boolean.FALSE.equals(d.get("replaced")) && "PENDING".equals(d.get("review_status"))).count();
            count(cards,"Supporting document review",pending,"Pending documents in your queue","/hr-certification/leave");
            count(cards,"Configuration problems",issues.list().size(),"Review pending leave issues","/leave-operations/issues");
            cards.add(new Card("Employees","Directory","Manage employee records","/employees"));
        }
        if (roles.contains("ROLE_SYSTEM_ADMIN")) {
            cards.add(new Card("Accounts","Manage","Accounts and access recovery","/accounts"));
            cards.add(new Card("Office / Head configuration","Configure","Departments and signing authorities","/admin/signing-authorities"));
            cards.add(new Card("System configuration","Configure","Leave types and requirements","/admin/leave-types"));
        }
        return List.copyOf(cards);
    }

    private static void count(List<Card> cards,String title,long count,String description,String href) {
        cards.add(new Card(title,Long.toString(count),description,href));
    }
    public record Card(String title,String value,String description,String href) {}
}
