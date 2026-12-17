package gov.lgu.hrmis.leave.type;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
public class LeaveTypeForm {
    @NotBlank @Pattern(regexp="[A-Z][A-Z0-9_]{0,29}") private String code;
    @NotBlank @Size(max=150) private String name;
    @Size(max=1000) private String description;
     private boolean active = true;
     private boolean creditBased = true;
    @PositiveOrZero private Long version;
    public String getCode() { return code; }
    public void setCode(String value) { code = value == null ? null : value.strip(); }
    public String getName() { return name; }
    public void setName(String value) { name = value == null ? null : value.strip(); }
    public String getDescription() { return description; }
    public void setDescription(String value) { description = value == null ? null : value.strip(); }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { active = value; }
    public boolean isCreditBased() { return creditBased; }
    public void setCreditBased(boolean value) { creditBased = value; }
    public Long getVersion() { return version; }
    public void setVersion(Long value) { version = value; }
}
