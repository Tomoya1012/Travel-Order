package gov.lgu.hrmis.identity.dto;

import gov.lgu.hrmis.identity.entity.RoleCode;
import jakarta.validation.constraints.*;
import java.util.Set;
import java.util.UUID;

/** Form-only secrets are never copied to account views or audit records. */
public class PasswordResetForm {

    private String temporaryPassword;

    private String confirmPassword;

    private String operatorPassword;

    @NotBlank(message = "Record the recovery request or verification reference.")
    @Size(max = 500)
    private String reason;

    private boolean identityVerified;

    @NotNull(message = "Reload the account before resetting its password.")
    @PositiveOrZero
    private Long credentialsVersion;

    public String getTemporaryPassword() { return temporaryPassword; }
    public void setTemporaryPassword(String temporaryPassword) { this.temporaryPassword = temporaryPassword; }

    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }

    public String getOperatorPassword() { return operatorPassword; }
    public void setOperatorPassword(String operatorPassword) { this.operatorPassword = operatorPassword; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason == null ? null : reason.strip(); }

    public boolean isIdentityVerified() { return identityVerified; }
    public void setIdentityVerified(boolean identityVerified) { this.identityVerified = identityVerified; }

    public Long getCredentialsVersion() { return credentialsVersion; }
    public void setCredentialsVersion(Long credentialsVersion) { this.credentialsVersion = credentialsVersion; }
}

