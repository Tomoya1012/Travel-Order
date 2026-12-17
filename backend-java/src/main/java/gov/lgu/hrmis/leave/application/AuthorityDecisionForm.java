package gov.lgu.hrmis.leave.application;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
/** Explicit section 7.C/7.D inputs; never instructions to post leave credits. */
public class AuthorityDecisionForm {
 @NotNull @PositiveOrZero private Long version;
 @NotNull private AuthorityDecision decision;
 @Size(max=1000) private String remarks;
 @DecimalMin("0") @Digits(integer=5,fraction=3) private BigDecimal daysWithPay,daysWithoutPay;
 @Size(max=500) private String otherParticulars;
 public Long getVersion(){return version;} public void setVersion(Long v){version=v;}
 public AuthorityDecision getDecision(){return decision;} public void setDecision(AuthorityDecision v){decision=v;}
 public String getRemarks(){return remarks;} public void setRemarks(String v){remarks=v;}
 public BigDecimal getDaysWithPay(){return daysWithPay;} public void setDaysWithPay(BigDecimal v){daysWithPay=v;}
 public BigDecimal getDaysWithoutPay(){return daysWithoutPay;} public void setDaysWithoutPay(BigDecimal v){daysWithoutPay=v;}
 public String getOtherParticulars(){return otherParticulars;} public void setOtherParticulars(String v){otherParticulars=v;}
}
