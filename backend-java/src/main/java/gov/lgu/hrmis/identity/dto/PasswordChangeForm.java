package gov.lgu.hrmis.identity.dto;

import gov.lgu.hrmis.identity.entity.RoleCode;
import jakarta.validation.constraints.*;
import java.util.Set;
import java.util.UUID;

/** Form-only secrets are never copied to account views or audit records. */
public class PasswordChangeForm {

    private String currentPassword;

    private String newPassword;

    private String confirmPassword;

    public String getCurrentPassword() { return currentPassword; }
    public void setCurrentPassword(String currentPassword) { this.currentPassword = currentPassword; }

    public String getNewPassword() { return newPassword; }
    public void setNewPassword(String newPassword) { this.newPassword = newPassword; }

    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
}

