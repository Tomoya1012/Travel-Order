package gov.lgu.hrmis.identity.service;

import java.nio.charset.StandardCharsets;

public final class PasswordRules {
    private PasswordRules() { }

    public static void validate(String password, String confirmation) {
        if (password == null || password.isBlank() || password.length() < 8
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new AccountOperationException("Use a password with at least 8 characters and at most 72 UTF-8 bytes.");
        }
        if (!password.equals(confirmation)) {
            throw new AccountOperationException("The new password and confirmation must match.");
        }
    }
}
