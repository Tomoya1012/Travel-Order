package gov.lgu.hrmis.identity.dto;

import gov.lgu.hrmis.identity.entity.RoleCode;
import jakarta.validation.constraints.*;
import java.util.Set;
import java.util.UUID;

/** Form-only secrets are never copied to account views or audit records. */
public class AccountCreateForm {

    @NotBlank(message = "Enter a username.")
    @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{2,99}", message = "Username must be 3-100 letters, digits, dots, underscores or hyphens.")
    private String username;

    @Email(message = "Enter a valid email address.")
    @Size(max = 254)
    private String email;

    private UUID employeeId;

    @NotEmpty(message = "Select at least one role.")
    private Set<RoleCode> roles = Set.of(RoleCode.EMPLOYEE);

    private String temporaryPassword;

    private String confirmPassword;

    private String operatorPassword;

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username == null ? null : username.strip(); }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email == null || email.isBlank() ? null : email.strip(); }

    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID employeeId) { this.employeeId = employeeId; }

    public Set<RoleCode> getRoles() { return roles; }
    public void setRoles(Set<RoleCode> roles) { this.roles = roles; }

    public String getTemporaryPassword() { return temporaryPassword; }
    public void setTemporaryPassword(String temporaryPassword) { this.temporaryPassword = temporaryPassword; }

    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }

    public String getOperatorPassword() { return operatorPassword; }
    public void setOperatorPassword(String operatorPassword) { this.operatorPassword = operatorPassword; }
}

