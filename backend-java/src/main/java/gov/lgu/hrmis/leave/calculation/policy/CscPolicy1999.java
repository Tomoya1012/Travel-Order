package gov.lgu.hrmis.leave.calculation.policy;

import gov.lgu.hrmis.leave.FoundationValidationException;
import java.math.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Component;

/** Literal CSC MC 14 s.1999 section 27 Tables I-IV, verified against CSC scans, pages 3-6. */
@Component
public class CscPolicy1999 implements CscLeavePolicy {
    public static final String VERSION="CSC_VL_SL_1999_V1";
    public static final LocalDate EFFECTIVE_FROM=LocalDate.of(1999,8,23);
    public static final String SOURCE="https://csc.gov.ph/phocadownload/userupload/irmo/mc/1999/mc14s1999.pdf";
    private static final List<BigDecimal> MONTHS=values("0.000 1.250 2.500 3.750 5.000 6.250 7.500 8.750 10.000 11.250 12.500 13.750 15.000");
    private static final List<BigDecimal> DAYS=values("0.000 0.042 0.083 0.125 0.167 0.208 0.250 0.292 0.333 0.375 0.417 0.458 0.500 0.542 0.583 0.625 0.667 0.708 0.750 0.792 0.833 0.875 0.917 0.958 1.000 1.042 1.083 1.125 1.167 1.208 1.250");
    // Index = verified days present * 2. Preserve printed values, including .062, .312, .437, .562.
    private static final List<BigDecimal> HALF_DAYS=values(
        "0.000 0.021 0.042 0.062 0.083 0.104 0.125 0.146 0.167 0.187 0.208 0.229 0.250 0.271 0.292 0.312 0.333 0.354 0.375 0.396 0.417 0.437 0.458 0.479 0.500 0.521 0.542 0.562 0.583 0.604 0.625 0.646 0.667 0.687 0.708 0.729 0.750 0.771 0.792 0.813 0.833 0.854 0.875 0.896 0.917 0.938 0.958 0.979 1.000 1.021 1.042 1.063 1.083 1.104 1.125 1.146 1.167 1.188 1.208 1.229 1.250");
    private static final List<BigDecimal> MINUTES=values(
        "0.000 0.002 0.004 0.006 0.008 0.010 0.012 0.015 0.017 0.019 0.021 0.023 0.025 0.027 0.029 0.031 0.033 0.035 0.037 0.040 0.042 0.044 0.046 0.048 0.050 0.052 0.054 0.056 0.058 0.060 0.062 0.065 0.067 0.069 0.071 0.073 0.075 0.077 0.079 0.081 0.083 0.085 0.087 0.090 0.092 0.094 0.096 0.098 0.100 0.102 0.104 0.106 0.108 0.110 0.112 0.115 0.117 0.119 0.121 0.123 0.125");
    private static final BigDecimal HOUR_UNITS=new BigDecimal("0.125");
    public String version() { return VERSION; }
    public BigDecimal monthly(int months) { return lookup(MONTHS,months,1,12,"Use 1-12 verified qualifying full months."); }
    public BigDecimal daily(int days) { return lookup(DAYS,days,0,30,"Use 0-30 verified applicable service days."); }
    public BigDecimal tableIII(BigDecimal present,BigDecimal lwop) {
        if(present==null||lwop==null||present.signum()<0||lwop.signum()<0||present.add(lwop).compareTo(new BigDecimal("30"))!=0) {
            throw new FoundationValidationException("Table III requires verified present and LWOP quantities totaling its 30-day basis.");
        }
        try { return lookup(HALF_DAYS,present.multiply(new BigDecimal("2")).intValueExact(),0,60,"Table III supports half-day increments on its 30-day basis."); }
        catch(ArithmeticException invalid) { throw new FoundationValidationException("Table III supports half-day increments; do not interpolate unsupported fractions."); }
    }
    public BigDecimal timeUnits(int minutes) {
        if(minutes<0||minutes>1440) throw new FoundationValidationException("Working duration must be between zero and 1440 minutes.");
        // Convert each date once: whole hours plus the exact printed remainder-minute entry.
        return CreditPrecision.exact(HOUR_UNITS.multiply(BigDecimal.valueOf(minutes/60)).add(MINUTES.get(minutes%60)));
    }
    public PolicyReference reference(String rule) { return new PolicyReference("CSC_MC_14_1999",VERSION,EFFECTIVE_FROM,rule,SOURCE); }
    private static List<BigDecimal> values(String text) { return Arrays.stream(text.split(" ")).map(BigDecimal::new).toList(); }
    private BigDecimal lookup(List<BigDecimal> table,int index,int min,int max,String message) {
        if(index<min||index>max) throw new FoundationValidationException(message);
        return table.get(index);
    }
}
