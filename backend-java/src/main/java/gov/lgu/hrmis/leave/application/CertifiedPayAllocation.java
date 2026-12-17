package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.leave.FoundationValidationException;
import java.math.BigDecimal;

/** Entire certified charge is paid when affordable; otherwise entirely unpaid. No partial split. */
public record CertifiedPayAllocation(BigDecimal daysWithPay, BigDecimal daysWithoutPay,
        BigDecimal deduction, BigDecimal balanceAfter) {
    public static CertifiedPayAllocation derive(BigDecimal charge, BigDecimal balance) {
        if (charge == null || charge.signum() <= 0 || balance == null || balance.signum() < 0) {
            throw new FoundationValidationException("A positive charge and verified nonnegative balance are required.");
        }
        boolean paid = balance.compareTo(charge) >= 0;
        BigDecimal deduction = paid ? charge : BigDecimal.ZERO.setScale(3);
        return new CertifiedPayAllocation(deduction, paid ? BigDecimal.ZERO.setScale(3) : charge,
                deduction, balance.subtract(deduction));
    }
}
