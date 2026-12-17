package gov.lgu.hrmis.leave.calculation;
import gov.lgu.hrmis.leave.FoundationValidationException;
import java.math.BigDecimal;
/** One date may specify a fraction of its effective working duration OR an exact minute quantity. */
public record PartialDay(BigDecimal fraction,Integer minutes) {
    public int requestedMinutes(int scheduledMinutes) {
        if((fraction==null)==(minutes==null)) throw new FoundationValidationException("Choose either a day fraction or a minute quantity.");
        if(minutes!=null) {
            if(minutes<0||minutes>scheduledMinutes) throw new FoundationValidationException("Partial minutes exceed the effective scheduled duration.");
            return minutes;
        }
        if(fraction.signum()<=0||fraction.compareTo(BigDecimal.ONE)>0) throw new FoundationValidationException("Day fraction must be greater than zero and at most one.");
        try { return fraction.multiply(BigDecimal.valueOf(scheduledMinutes)).intValueExact(); }
        catch(ArithmeticException invalid) { throw new FoundationValidationException("This fraction produces partial minutes. Supply an exact whole-minute quantity."); }
    }
}
