package gov.lgu.hrmis.leave.calculation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
public class AccrualPreviewForm {
    @NotNull private UUID employeeId;
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate startDate;
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate endDate;
    @NotBlank private String policyVersion = gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999.VERSION;
    @NotNull private ServiceBasis basis;
    @Min(1) @Max(12) private Integer qualifyingMonths;
    @Min(0) @Max(30) private Integer serviceDays;
    @DecimalMin("0") @DecimalMax("30") private java.math.BigDecimal daysPresent;
    @DecimalMin("0") @DecimalMax("30") private java.math.BigDecimal lwopDays;
     private boolean verified;
     private boolean eligibilityConfirmed;
     private boolean tableIIIConfirmed;
    @Size(max=200) private String sourceReference;
    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID value) { employeeId=value; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate value) { startDate=value; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate value) { endDate=value; }
    public String getPolicyVersion() { return policyVersion; }
    public void setPolicyVersion(String value) { policyVersion=value==null?null:value.strip(); }
    public ServiceBasis getBasis() { return basis; }
    public void setBasis(ServiceBasis value) { basis=value; }
    public Integer getQualifyingMonths() { return qualifyingMonths; }
    public void setQualifyingMonths(Integer value) { qualifyingMonths=value; }
    public Integer getServiceDays() { return serviceDays; }
    public void setServiceDays(Integer value) { serviceDays=value; }
    public java.math.BigDecimal getDaysPresent() { return daysPresent; }
    public void setDaysPresent(java.math.BigDecimal value) { daysPresent=value; }
    public java.math.BigDecimal getLwopDays() { return lwopDays; }
    public void setLwopDays(java.math.BigDecimal value) { lwopDays=value; }
    public boolean isVerified() { return verified; }
    public void setVerified(boolean value) { verified=value; }
    public boolean isEligibilityConfirmed() { return eligibilityConfirmed; }
    public void setEligibilityConfirmed(boolean value) { eligibilityConfirmed=value; }
    public boolean isTableIIIConfirmed() { return tableIIIConfirmed; }
    public void setTableIIIConfirmed(boolean value) { tableIIIConfirmed=value; }
    public String getSourceReference() { return sourceReference; }
    public void setSourceReference(String value) { sourceReference=value==null?null:value.strip(); }

}
