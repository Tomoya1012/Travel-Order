package gov.lgu.hrmis.leave.account;
import gov.lgu.hrmis.common.persistence.UuidEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
@Entity @Immutable @Table(name="leave_accounts")
public class LeaveAccount extends UuidEntity {
    @Column(name="employee_id",nullable=false,updatable=false) private UUID employeeId;
    @Column(name="leave_type_id",nullable=false,updatable=false) private UUID leaveTypeId;
    @Column(name="opening_balance",nullable=false,updatable=false,precision=14,scale=3) private BigDecimal openingBalance;
    @Column(name="opening_as_of",nullable=false,updatable=false) private LocalDate openingAsOf;
    @Column(name="verified_by",nullable=false,updatable=false) private UUID verifiedBy;
    @Column(name="verified_at",nullable=false,updatable=false) private Instant verifiedAt;
    protected LeaveAccount() {}
    public LeaveAccount(UUID employeeId, UUID leaveTypeId, BigDecimal openingBalance, LocalDate openingAsOf, UUID verifiedBy) {
        this.employeeId=employeeId; this.leaveTypeId=leaveTypeId; this.openingBalance=openingBalance; this.openingAsOf=openingAsOf; this.verifiedBy=verifiedBy; this.verifiedAt=Instant.now();
    }
    public UUID getEmployeeId() { return employeeId; }
    public UUID getLeaveTypeId() { return leaveTypeId; }
    public BigDecimal getOpeningBalance() { return openingBalance; }
    public LocalDate getOpeningAsOf() { return openingAsOf; }
    public UUID getVerifiedBy() { return verifiedBy; }
    public Instant getVerifiedAt() { return verifiedAt; }
}
