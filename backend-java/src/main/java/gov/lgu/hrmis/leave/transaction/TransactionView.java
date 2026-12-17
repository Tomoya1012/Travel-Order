package gov.lgu.hrmis.leave.transaction;
import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
public record TransactionView(UUID id, TransactionType type, BigDecimal amount, LocalDate effectiveDate, String source, String reference, UUID createdBy, String creatorLabel, Instant createdAt, String remarks, UUID compensatesId, String correctionReference) {
    public static TransactionView from(LeaveTransaction t, String creatorLabel, String correctionReference) { return new TransactionView(t.getId(),t.getTransactionType(),t.getTransactionType().debit()?t.getAmount().negate():t.getAmount(),t.getEffectiveDate(),t.getSource(),t.getReference(),t.getCreatedBy(),creatorLabel,t.getCreatedAt(),t.getRemarks(),t.getCompensatesId(),correctionReference); }
}
