package gov.lgu.hrmis.leave.calculation;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.calculation.policy.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.*;

/** Expected values transcribed independently from official CSC MC14/1999 scans, Tables I-IV pp.3-6. */
class CscPolicyTest {
    private final CscPolicy1999 policy=new CscPolicy1999();
    private final CscAccrualCalculator accrual=new CscAccrualCalculator(new CscPolicyRegistry(List.of(policy)));
    @ParameterizedTest @CsvFileSource(resources="/csc/table-i.csv",numLinesToSkip=1)
    void mc14Section27TableIQualifyingMonths(int months,String expected) {
        var facts=new VerifiedServiceFacts(LocalDate.of(2025,1,1),LocalDate.of(2025,months,1).withDayOfMonth(LocalDate.of(2025,months,1).lengthOfMonth()),
            ServiceBasis.QUALIFYING_FULL_MONTHS,months,null,null,null,true,true,false,"Fictional verified service record");
        var result=accrual.calculate(policy.version(),facts);
        assertThat(result.vacationEarned()).isEqualByComparingTo(expected);
        assertThat(result.sickEarned()).isEqualByComparingTo(expected);
        assertThat(result.policy().rule()).isEqualTo("SECTION_27_TABLE_I");
    }
    @ParameterizedTest @CsvFileSource(resources="/csc/table-ii.csv",numLinesToSkip=1)
    void mc14Section27TableIIDailyService(int days,String expected) {
        assertThat(policy.daily(days)).isEqualByComparingTo(expected).hasScaleOf(3);
    }
    @ParameterizedTest @CsvFileSource(resources="/csc/table-iii.csv",numLinesToSkip=1)
    void mc14Section27TableIIIPrintedHalfDayLwopValues(String present,String lwop,String expected) {
        assertThat(policy.tableIII(new BigDecimal(present),new BigDecimal(lwop))).isEqualByComparingTo(expected).hasScaleOf(3);
    }
    @ParameterizedTest @CsvFileSource(resources="/csc/table-iv-minutes.csv",numLinesToSkip=1)
    void mc14Section27TableIVPrintedMinuteValues(int minutes,String expected) {
        assertThat(policy.timeUnits(minutes)).isEqualByComparingTo(expected).hasScaleOf(3);
    }
    @ParameterizedTest @CsvSource({"60,0.125","120,0.250","180,0.375","240,0.500","300,0.625","360,0.750","420,0.875","480,1.000","600,1.250"})
    void tableIVHoursAndResolution2600838TenHourDay(int minutes,String expected) {
        assertThat(policy.timeUnits(minutes)).isEqualByComparingTo(expected).hasScaleOf(3);
    }
    @Test void partialServiceIsExplicitAndDoesNotExtrapolateFullMonth() {
        var facts=new VerifiedServiceFacts(LocalDate.of(2026,7,20),LocalDate.of(2026,7,31),ServiceBasis.VERIFIED_DAILY_SERVICE,
            null,12,null,null,true,true,false,"Verified assumption/separation facts");
        assertThat(accrual.calculate(policy.version(),facts).vacationEarned()).isEqualByComparingTo("0.500");
    }
    @Test void tableIIIRequiresApplicabilityAndDoesNotInterpolateQuarterDays() {
        var facts=new VerifiedServiceFacts(LocalDate.of(2026,7,1),LocalDate.of(2026,7,31),ServiceBasis.TABLE_III_LWOP_NO_VL,
            null,null,new BigDecimal("29.5"),new BigDecimal("0.5"),true,true,false,"Verified LWOP facts");
        assertThat(accrual.calculate(policy.version(),facts).complete()).isFalse();
        var confirmed=new VerifiedServiceFacts(facts.startDate(),facts.endDate(),facts.basis(),null,null,facts.daysPresent(),facts.lwopDays(),true,true,true,facts.sourceReference());
        assertThat(accrual.calculate(policy.version(),confirmed).vacationEarned()).isEqualByComparingTo("1.229");
        assertThatThrownBy(()->policy.tableIII(new BigDecimal("29.75"),new BigDecimal("0.25"))).isInstanceOf(FoundationValidationException.class);
    }
    @Test void unverifiedOrIneligibleServiceNeverProducesAnEarning() {
        var facts=new VerifiedServiceFacts(LocalDate.of(2026,7,1),LocalDate.of(2026,7,31),ServiceBasis.QUALIFYING_FULL_MONTHS,1,null,null,null,false,false,false,null);
        var result=accrual.calculate(policy.version(),facts);
        assertThat(result.complete()).isFalse();assertThat(result.vacationEarned()).isNull();assertThat(result.warnings()).hasSize(2);
    }
    @Test void contradictoryServiceInputsAndInvalidQuantitiesFail() {
        var facts=new VerifiedServiceFacts(LocalDate.of(2026,7,1),LocalDate.of(2026,7,31),ServiceBasis.QUALIFYING_FULL_MONTHS,1,30,null,null,true,true,false,"Verified");
        assertThatThrownBy(()->accrual.calculate(policy.version(),facts)).isInstanceOf(FoundationValidationException.class);
        assertThatThrownBy(()->policy.monthly(13)).isInstanceOf(FoundationValidationException.class);
        assertThatThrownBy(()->policy.daily(31)).isInstanceOf(FoundationValidationException.class);
        assertThatThrownBy(()->policy.tableIII(new BigDecimal("29"),new BigDecimal("2"))).isInstanceOf(FoundationValidationException.class);
    }
    @Test void fractionalMinutesAreNotSilentlyRoundedAndTableValuesStayExact() {
        assertThat(new PartialDay(new BigDecimal("0.500"),null).requestedMinutes(480)).isEqualTo(240);
        assertThat(new PartialDay(new BigDecimal("0.500"),null).requestedMinutes(600)).isEqualTo(300);
        assertThatThrownBy(()->new PartialDay(new BigDecimal("0.333"),null).requestedMinutes(480)).isInstanceOf(FoundationValidationException.class);
        assertThat(policy.timeUnits(90)).isEqualByComparingTo("0.187");
        assertThat(policy.timeUnits(30)).isEqualByComparingTo("0.062");
        assertThatThrownBy(()->CreditPrecision.exact(new BigDecimal("0.0001"))).isInstanceOf(ArithmeticException.class);
    }
    @Test void policyVersionAndEffectiveDateAreExplicitAndUnknownVersionsFail() {
        var registry=new CscPolicyRegistry(List.of(policy));
        assertThat(registry.resolve(policy.version(),LocalDate.of(2026,1,1)).reference("TABLE_II").effectiveFrom()).isEqualTo(LocalDate.of(1999,8,23));
        assertThatThrownBy(()->registry.resolve("UNKNOWN",LocalDate.of(2026,1,1))).isInstanceOf(FoundationValidationException.class);
        assertThatThrownBy(()->registry.resolve(policy.version(),LocalDate.of(1999,1,1))).isInstanceOf(FoundationValidationException.class);
    }
}
