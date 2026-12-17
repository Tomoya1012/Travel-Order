package gov.lgu.hrmis.leave.transaction;
public enum TransactionType {
    OPENING_BALANCE, ACCRUAL, DEDUCTION, ADJUSTMENT_CREDIT, ADJUSTMENT_DEBIT;
    public boolean debit() { return this == DEDUCTION || this == ADJUSTMENT_DEBIT; }
}
