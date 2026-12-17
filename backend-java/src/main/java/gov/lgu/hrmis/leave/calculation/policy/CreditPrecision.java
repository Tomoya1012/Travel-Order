package gov.lgu.hrmis.leave.calculation.policy;
import java.math.*;
/** Credit arithmetic is exact to ledger scale; explanatory hours have a separate display scale. */
public final class CreditPrecision {
    public static final int SCALE=3;
    public static final BigDecimal ZERO=new BigDecimal("0.000");
    private CreditPrecision() {}
    public static BigDecimal exact(BigDecimal value) { return value.setScale(SCALE,RoundingMode.UNNECESSARY); }
    public static BigDecimal hours(long minutes) { return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60),6,RoundingMode.HALF_UP); }
}
