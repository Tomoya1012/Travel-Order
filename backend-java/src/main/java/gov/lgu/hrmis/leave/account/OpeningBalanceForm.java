package gov.lgu.hrmis.leave.account;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
public class OpeningBalanceForm {
    @NotNull private UUID employeeId;
    @NotNull private UUID leaveTypeId;
    @NotNull @DecimalMin("0") @Digits(integer=11,fraction=3) private BigDecimal amount;
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate effectiveDate;
    @NotBlank @Size(max=50) private String source = "VERIFIED_IMPORT";
    @NotBlank @Size(max=150) private String reference;
    @Size(max=1000) private String remarks;
    @AssertTrue(message="Verify the opening balance against the source record.") private boolean verified;
    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID value) { employeeId = value; }
    public UUID getLeaveTypeId() { return leaveTypeId; }
    public void setLeaveTypeId(UUID value) { leaveTypeId = value; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal value) { amount = value; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public void setEffectiveDate(LocalDate value) { effectiveDate = value; }
    public String getSource() { return source; }
    public void setSource(String value) { source = value == null ? null : value.strip(); }
    public String getReference() { return reference; }
    public void setReference(String value) { reference = value == null ? null : value.strip(); }
    public String getRemarks() { return remarks; }
    public void setRemarks(String value) { remarks = value == null ? null : value.strip(); }
    public boolean isVerified() { return verified; }
    public void setVerified(boolean value) { verified = value; }
}
