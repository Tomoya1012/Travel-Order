package gov.lgu.hrmis.identity.dto;

import gov.lgu.hrmis.identity.entity.RoleCode;
import jakarta.validation.constraints.*;
import java.util.LinkedHashSet;
import java.util.Set;

public class AccountEditForm {
    private boolean enabled;
    @NotEmpty private Set<@NotNull RoleCode> roles = new LinkedHashSet<>();
    @NotNull @PositiveOrZero private Long credentialsVersion;
    @NotBlank private String operatorPassword;
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean value) { enabled = value; }
    public Set<RoleCode> getRoles() { return roles; }
    public void setRoles(Set<RoleCode> value) { roles = value; }
    public Long getCredentialsVersion() { return credentialsVersion; }
    public void setCredentialsVersion(Long value) { credentialsVersion = value; }
    public String getOperatorPassword() { return operatorPassword; }
    public void setOperatorPassword(String value) { operatorPassword = value; }
}
