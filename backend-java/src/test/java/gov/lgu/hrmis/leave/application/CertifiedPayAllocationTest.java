package gov.lgu.hrmis.leave.application;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CertifiedPayAllocationTest {
    @Test void exactBalancePaysEntireCharge() {
        var result = CertifiedPayAllocation.derive(new BigDecimal("1.250"), new BigDecimal("1.250"));
        assertThat(result.daysWithPay()).isEqualByComparingTo("1.250");
        assertThat(result.daysWithoutPay()).isZero();
        assertThat(result.deduction()).isEqualByComparingTo("1.250");
        assertThat(result.balanceAfter()).isZero();
    }
    @Test void insufficientBalanceDoesNotPartiallyDeduct() {
        var result = CertifiedPayAllocation.derive(new BigDecimal("1.250"), new BigDecimal("1.249"));
        assertThat(result.daysWithPay()).isZero();
        assertThat(result.daysWithoutPay()).isEqualByComparingTo("1.250");
        assertThat(result.deduction()).isZero();
        assertThat(result.balanceAfter()).isEqualByComparingTo("1.249");
    }
    @Test void surplusBalanceIsNeverOverdrawn() {
        var result = CertifiedPayAllocation.derive(new BigDecimal("0.500"), new BigDecimal("12.750"));
        assertThat(result.balanceAfter()).isEqualByComparingTo("12.250");
    }
    @Test void zeroBalanceIsFullyUnpaid() {
        assertThat(CertifiedPayAllocation.derive(BigDecimal.ONE, BigDecimal.ZERO).daysWithoutPay()).isEqualByComparingTo("1");
    }
    @Test void invalidCertificationFailsClosed() {
        assertThatThrownBy(() -> CertifiedPayAllocation.derive(BigDecimal.ZERO, BigDecimal.ONE)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> CertifiedPayAllocation.derive(BigDecimal.ONE, new BigDecimal("-1"))).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> CertifiedPayAllocation.derive(BigDecimal.ONE, null)).isInstanceOf(RuntimeException.class);
    }
}
