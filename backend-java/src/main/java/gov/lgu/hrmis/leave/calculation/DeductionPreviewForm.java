package gov.lgu.hrmis.leave.calculation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
public class DeductionPreviewForm {
    @NotNull private UUID employeeId;
    @NotNull private UUID leaveTypeId;
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate startDate;
    @NotNull @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate endDate;
    @NotBlank private String policyVersion = gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999.VERSION;
     private boolean eligibilityConfirmed;
     private boolean ordinaryCalendarConfirmed;
     private boolean calendarVerified;
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate partialDate;
    @DecimalMin(value="0",inclusive=false) @DecimalMax("1") private java.math.BigDecimal fraction;
    @Min(0) @Max(1440) private Integer minutes;
    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID value) { employeeId=value; }
    public UUID getLeaveTypeId() { return leaveTypeId; }
    public void setLeaveTypeId(UUID value) { leaveTypeId=value; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate value) { startDate=value; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate value) { endDate=value; }
    public String getPolicyVersion() { return policyVersion; }
    public void setPolicyVersion(String value) { policyVersion=value==null?null:value.strip(); }
    public boolean isEligibilityConfirmed() { return eligibilityConfirmed; }
    public void setEligibilityConfirmed(boolean value) { eligibilityConfirmed=value; }
    public boolean isOrdinaryCalendarConfirmed() { return ordinaryCalendarConfirmed; }
    public void setOrdinaryCalendarConfirmed(boolean value) { ordinaryCalendarConfirmed=value; }
    public boolean isCalendarVerified() { return calendarVerified; }
    public void setCalendarVerified(boolean value) { calendarVerified=value; }
    public LocalDate getPartialDate() { return partialDate; }
    public void setPartialDate(LocalDate value) { partialDate=value; }
    public java.math.BigDecimal getFraction() { return fraction; }
    public void setFraction(java.math.BigDecimal value) { fraction=value; }
    public Integer getMinutes() { return minutes; }
    public void setMinutes(Integer value) { minutes=value; }

}
