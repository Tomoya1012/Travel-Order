package gov.lgu.hrmis.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Writes allowlisted event data in the caller's transaction; never accepts credentials. */
@Service
@Transactional
public class AuditService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final UserAccountRepository users;
    private final ObjectProvider<HttpServletRequest> requestProvider;

    public AuditService(JdbcTemplate jdbc, ObjectMapper json, UserAccountRepository users,
            ObjectProvider<HttpServletRequest> requestProvider) {
        this.jdbc = jdbc;
        this.json = json;
        this.users = users;
        this.requestProvider = requestProvider;
    }

    public void recordCurrentActor(String entityType, UUID entityId, String action,
            Map<String, Object> before, Map<String, Object> after) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("An authenticated account is required");
        }
        var actor = users.findByUsername(authentication.getName())
                .orElseThrow(() -> new AccessDeniedException("Account is unavailable"));
        record(actor.getId(), entityType, entityId, action, before, after);
    }

    public void record(UUID actorId, String entityType, UUID entityId, String action,
            Map<String, Object> before, Map<String, Object> after) {
        String address = null;
        String userAgent = null;
        if (org.springframework.web.context.request.RequestContextHolder.getRequestAttributes() != null) {
            HttpServletRequest request = requestProvider.getIfAvailable();
            if (request != null) {
                address = request.getRemoteAddr();
                String suppliedAgent = request.getHeader("User-Agent");
                userAgent = suppliedAgent == null ? null : suppliedAgent.substring(0, Math.min(512, suppliedAgent.length()));
            }
        }
        jdbc.update("""
                INSERT INTO audit_logs
                (actor_user_id, entity_type, entity_id, action, before_data, after_data, ip_address, user_agent)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS inet), ?)
                """, actorId, entityType, entityId, action, serialize(before), serialize(after), address, userAgent);
    }

    private String serialize(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        try {
            return json.writeValueAsString(values);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Audit event could not be recorded", exception);
        }
    }
}
