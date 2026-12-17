package gov.lgu.hrmis.leave.application;

import jakarta.validation.constraints.*;

public class HeadActionForm {
    @NotNull @PositiveOrZero private Long version;
    @NotNull private HeadDecision decision;
    @Size(max=1000) private String remarks;
    public Long getVersion() { return version; }
    public void setVersion(Long value) { version=value; }
    public HeadDecision getDecision() { return decision; }
    public void setDecision(HeadDecision value) { decision=value; }
    public String getRemarks() { return remarks; }
    public void setRemarks(String value) { remarks=value; }
}
