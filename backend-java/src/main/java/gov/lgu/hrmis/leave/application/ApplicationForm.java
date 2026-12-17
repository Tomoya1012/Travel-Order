package gov.lgu.hrmis.leave.application;
import java.time.LocalDate; import java.math.BigDecimal; import java.util.UUID;
import jakarta.validation.constraints.*; import org.springframework.format.annotation.DateTimeFormat;
public class ApplicationForm {
     private Long version;
    public Long getVersion(){return version;}
    public void setVersion(Long value){version=value;}
     private UUID leaveTypeId;
    public UUID getLeaveTypeId(){return leaveTypeId;}
    public void setLeaveTypeId(UUID value){leaveTypeId=value;}
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate startDate;
    public LocalDate getStartDate(){return startDate;}
    public void setStartDate(LocalDate value){startDate=value;}
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate endDate;
    public LocalDate getEndDate(){return endDate;}
    public void setEndDate(LocalDate value){endDate=value;}
     private DetailKind detailKind;
    public DetailKind getDetailKind(){return detailKind;}
    public void setDetailKind(DetailKind value){detailKind=value;}
    @Size(max=500) private String location;
    public String getLocation(){return location;}
    public void setLocation(String value){location=value==null?null:value.strip();}
    @Size(max=1000) private String illness;
    public String getIllness(){return illness;}
    public void setIllness(String value){illness=value==null?null:value.strip();}
    @Size(max=1000) private String remarks;
    public String getRemarks(){return remarks;}
    public void setRemarks(String value){remarks=value==null?null:value.strip();}
     private Commutation commutation;
    public Commutation getCommutation(){return commutation;}
    public void setCommutation(Commutation value){commutation=value;}
    @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) private LocalDate partialDate;
    public LocalDate getPartialDate(){return partialDate;}
    public void setPartialDate(LocalDate value){partialDate=value;}
    @Digits(integer=1,fraction=3) private BigDecimal partialFraction;
    public BigDecimal getPartialFraction(){return partialFraction;}
    public void setPartialFraction(BigDecimal value){partialFraction=value;}
    public static ApplicationForm from(LeaveApplication a){ var f=new ApplicationForm();
        f.version=a.version;
        f.leaveTypeId=a.leaveTypeId;
        f.startDate=a.startDate;
        f.endDate=a.endDate;
        f.detailKind=a.detailKind;
        f.location=a.location;
        f.illness=a.illness;
        f.remarks=a.remarks;
        f.commutation=a.commutation;
        f.partialDate=a.partialDate;
        f.partialFraction=a.partialFraction;
        return f; }
}
