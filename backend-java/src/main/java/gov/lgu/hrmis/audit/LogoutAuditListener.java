package gov.lgu.hrmis.audit;

import gov.lgu.hrmis.security.AccountPrincipal;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.stereotype.Component;

@Component
public class LogoutAuditListener {
    private final AuditService audit;
    public LogoutAuditListener(AuditService audit) { this.audit=audit; }

    @EventListener
    public void loggedOut(LogoutSuccessEvent event) {
        if (event.getAuthentication().getPrincipal() instanceof AccountPrincipal principal) {
            try {
                audit.record(principal.getUserId(),"USER_ACCOUNT",principal.getUserId(),"LOGOUT_SUCCESS",null,null);
            } catch (org.springframework.dao.DataAccessException exception) {
                // A DB outage must not prevent session invalidation. Never log exception payloads.
                org.slf4j.LoggerFactory.getLogger(LogoutAuditListener.class).warn("Logout audit unavailable");
            }
        }
    }
}
