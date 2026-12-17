package gov.lgu.hrmis.identity.bootstrap;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.entity.UserAccount;
import gov.lgu.hrmis.identity.entity.UserRole;
import gov.lgu.hrmis.identity.repository.RoleRepository;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.identity.repository.UserRoleRepository;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BootstrapAdminService {
    private final JdbcTemplate jdbc;
    private final UserAccountRepository users;
    private final RoleRepository roles;
    private final UserRoleRepository assignments;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    public BootstrapAdminService(JdbcTemplate jdbc, UserAccountRepository users, RoleRepository roles,
            UserRoleRepository assignments, PasswordEncoder encoder, AuditService audit) {
        this.jdbc = jdbc;
        this.users = users;
        this.roles = roles;
        this.assignments = assignments;
        this.encoder = encoder;
        this.audit = audit;
    }

    @Transactional
    public UUID createInitialAdministrator(String username, String password) {
        if (username == null || !username.matches("[A-Za-z0-9][A-Za-z0-9._-]{2,99}")) {
            throw new IllegalArgumentException("Bootstrap username must be 3-100 letters, digits, dots, underscores or hyphens");
        }
        if (password == null || password.isBlank() || password.length() < 8
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Bootstrap password must have at least 8 characters and at most 72 UTF-8 bytes");
        }
        // Serialize bootstrap commands, including an initially empty user table.
        jdbc.execute("LOCK TABLE user_accounts IN EXCLUSIVE MODE");
        if (users.count() != 0) {
            throw new IllegalStateException("Bootstrap requires an empty user account table; existing accounts are never changed");
        }
        var user = new UserAccount(null, username, null, encoder.encode(password));
        user.enable();
        users.saveAndFlush(user);
        var role = roles.findByCode(RoleCode.SYSTEM_ADMIN).orElseThrow();
        assignments.saveAndFlush(new UserRole(user, role, null));
        audit.record(user.getId(), "USER_ACCOUNT", user.getId(), "ACCOUNT_BOOTSTRAPPED", null,
                Map.of("username", username, "enabled", true));
        audit.record(user.getId(), "USER_ACCOUNT", user.getId(), "ROLE_ASSIGNED", null,
                Map.of("role", RoleCode.SYSTEM_ADMIN.name()));
        return user.getId();
    }
}
