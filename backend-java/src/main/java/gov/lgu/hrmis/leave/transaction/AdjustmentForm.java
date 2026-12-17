package gov.lgu.hrmis.leave.transaction;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
public class AdjustmentForm {
    @NotNull private TransactionType type;
    @NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=11,fraction=3) private BigDecimal amount;
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate effectiveDate;
    @NotBlank @Size(max=150) private String reference;
    @NotBlank @Size(max=1000) private String remarks;
     private UUID compensatesId;
    public TransactionType getType() { return type; }
    public void setType(TransactionType value) { type = value; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal value) { amount = value; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public void setEffectiveDate(LocalDate value) { effectiveDate = value; }
    public String getReference() { return reference; }
    public void setReference(String value) { reference = value == null ? null : value.strip(); }
    public String getRemarks() { return remarks; }
    public void setRemarks(String value) { remarks = value == null ? null : value.strip(); }
    public UUID getCompensatesId() { return compensatesId; }
    public void setCompensatesId(UUID value) { compensatesId = value; }
}
