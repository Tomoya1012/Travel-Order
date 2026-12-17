package gov.lgu.hrmis.identity.authority;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
public class AuthorityForm {
    @NotNull private gov.lgu.hrmis.identity.entity.AuthorityType authorityType;
    @NotNull private UUID userId;
     private UUID departmentId;
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate effectiveFrom;
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate effectiveTo;
     private boolean active = true;
    @PositiveOrZero private Long version;
    public gov.lgu.hrmis.identity.entity.AuthorityType getAuthorityType() { return authorityType; }
    public void setAuthorityType(gov.lgu.hrmis.identity.entity.AuthorityType value) { authorityType = value; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID value) { userId = value; }
    public UUID getDepartmentId() { return departmentId; }
    public void setDepartmentId(UUID value) { departmentId = value; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate value) { effectiveFrom = value; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate value) { effectiveTo = value; }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { active = value; }
    public Long getVersion() { return version; }
    public void setVersion(Long value) { version = value; }
}
