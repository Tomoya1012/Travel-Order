package gov.lgu.hrmis.identity.dto;

import java.util.List;
import java.util.UUID;

/** Deliberately contains neither a password nor a password hash. */
public record AccountView(UUID id, String username, String email, String employeeLabel,
        List<String> roles, boolean enabled, boolean locked, boolean passwordChangeRequired,
        long credentialsVersion) { }
