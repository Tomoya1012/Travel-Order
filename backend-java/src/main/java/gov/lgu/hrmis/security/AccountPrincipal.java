package gov.lgu.hrmis.security;

import java.util.Collection;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;

/** Session identity contains no persisted password hash or attached JPA entity. */
public final class AccountPrincipal extends User {

    private final UUID userId;
    private final long credentialsVersion;
    private final boolean passwordChangeRequired;

    public AccountPrincipal(UUID userId, String username, Collection<? extends GrantedAuthority> authorities) {
        this(userId, username, authorities, 0, false);
    }

    public AccountPrincipal(UUID userId, String username, Collection<? extends GrantedAuthority> authorities,
            long credentialsVersion, boolean passwordChangeRequired) {
        super(username, "", authorities);
        this.userId = userId;
        this.credentialsVersion = credentialsVersion;
        this.passwordChangeRequired = passwordChangeRequired;
    }

    public UUID getUserId() {
        return userId;
    }

    public long getCredentialsVersion() { return credentialsVersion; }

    public boolean isPasswordChangeRequired() { return passwordChangeRequired; }
}
