package gov.lgu.hrmis.leave.transaction;
import gov.lgu.hrmis.common.persistence.UuidEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
@Entity @Immutable @Table(name="leave_transactions")
public class LeaveTransaction extends UuidEntity {
    @Column(name="leave_account_id",nullable=false,updatable=false) private UUID leaveAccountId;
    @Enumerated(EnumType.STRING) @Column(name="transaction_type",nullable=false,updatable=false,length=30) private TransactionType transactionType;
    @Column(nullable=false,updatable=false,precision=14,scale=3) private BigDecimal amount;
    @Column(name="effective_date",nullable=false,updatable=false) private LocalDate effectiveDate;
    @Column(nullable=false,updatable=false,length=50) private String source;
    @Column(nullable=false,updatable=false,length=150) private String reference;
    @Column(name="created_by",nullable=false,updatable=false) private UUID createdBy;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    @Column(updatable=false,length=1000) private String remarks;
    @Column(name="compensates_id",updatable=false) private UUID compensatesId;
    protected LeaveTransaction() {}
    public LeaveTransaction(UUID accountId, TransactionType type, BigDecimal amount, LocalDate date, String source, String reference, UUID creator, String remarks, UUID compensatesId) {
        this.leaveAccountId=accountId; this.transactionType=type; this.amount=amount; this.effectiveDate=date; this.source=source; this.reference=reference; this.createdBy=creator; this.createdAt=Instant.now(); this.remarks=remarks; this.compensatesId=compensatesId;
    }
    public UUID getLeaveAccountId() { return leaveAccountId; }
    public TransactionType getTransactionType() { return transactionType; }
    public BigDecimal getAmount() { return amount; }
    public LocalDate getEffectiveDate() { return effectiveDate; }
    public String getSource() { return source; }
    public String getReference() { return reference; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public String getRemarks() { return remarks; }
    public UUID getCompensatesId() { return compensatesId; }
}
