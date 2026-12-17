package gov.lgu.hrmis.leave.application;
import gov.lgu.hrmis.common.persistence.AuditedEntity;
import jakarta.persistence.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
@Entity @Table(name="leave_applications")
public class LeaveApplication extends AuditedEntity {
    @Version long version;
    int revision;
    UUID directHeadAssignmentId;
    Long directHeadVersion;
    public boolean isDirectToMayor(){return directHeadAssignmentId!=null;}
    public int getRevision() { return revision; }
    public boolean isEditable() { return status==ApplicationStatus.DRAFT || status==ApplicationStatus.RETURNED_FOR_CORRECTION; }
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition="jsonb") String calculationSnapshot;
    public String getCalculationSnapshot() { return calculationSnapshot; }
    public long getVersion() { return version; }
    public LeaveApplication() { status=ApplicationStatus.DRAFT; }
    UUID employeeId;
    public UUID getEmployeeId() { return employeeId; }
    UUID createdBy;
    public UUID getCreatedBy() { return createdBy; }
    String reference;
    public String getReference() { return reference; }
    @Enumerated(EnumType.STRING) ApplicationStatus status;
    public ApplicationStatus getStatus() { return status; }
    UUID leaveTypeId;
    public UUID getLeaveTypeId() { return leaveTypeId; }
    LocalDate startDate;
    public LocalDate getStartDate() { return startDate; }
    LocalDate endDate;
    public LocalDate getEndDate() { return endDate; }
    @Enumerated(EnumType.STRING) DetailKind detailKind;
    public DetailKind getDetailKind() { return detailKind; }
    @Column(length=500) String location;
    public String getLocation() { return location; }
    @Column(length=1000) String illness;
    public String getIllness() { return illness; }
    @Column(length=1000) String remarks;
    public String getRemarks() { return remarks; }
    @Enumerated(EnumType.STRING) Commutation commutation;
    public Commutation getCommutation() { return commutation; }
    LocalDate partialDate;
    public LocalDate getPartialDate() { return partialDate; }
    @Column(precision=14,scale=3) BigDecimal partialFraction;
    public BigDecimal getPartialFraction() { return partialFraction; }
    Instant submittedAt;
    public Instant getSubmittedAt() { return submittedAt; }
    LocalDate filingDate;
    public LocalDate getFilingDate() { return filingDate; }
    @Column(precision=14,scale=3) BigDecimal workingDays;
    public BigDecimal getWorkingDays() { return workingDays; }
    @Column(precision=14,scale=3) BigDecimal estimatedCharge;
    public BigDecimal getEstimatedCharge() { return estimatedCharge; }
    UUID clearanceId;
    public UUID getClearanceId() { return clearanceId; }
    @Column(length=50) String employeeNoSnapshot;
    public String getEmployeeNoSnapshot() { return employeeNoSnapshot; }
    @Column(length=100) String firstNameSnapshot;
    public String getFirstNameSnapshot() { return firstNameSnapshot; }
    @Column(length=100) String lastNameSnapshot;
    public String getLastNameSnapshot() { return lastNameSnapshot; }
    @Column(length=100) String middleNameSnapshot;
    public String getMiddleNameSnapshot() { return middleNameSnapshot; }
    @Column(length=20) String suffixSnapshot;
    public String getSuffixSnapshot() { return suffixSnapshot; }
    UUID departmentIdSnapshot;
    public UUID getDepartmentIdSnapshot() { return departmentIdSnapshot; }
    @Column(length=200) String departmentSnapshot;
    public String getDepartmentSnapshot() { return departmentSnapshot; }
    @Column(length=200) String positionSnapshot;
    public String getPositionSnapshot() { return positionSnapshot; }
    @Column(precision=14,scale=2) BigDecimal salarySnapshot;
    public BigDecimal getSalarySnapshot() { return salarySnapshot; }
    @Column(length=50) String leaveCodeSnapshot;
    public String getLeaveCodeSnapshot() { return leaveCodeSnapshot; }
    @Column(length=150) String leaveNameSnapshot;
    public String getLeaveNameSnapshot() { return leaveNameSnapshot; }
}
