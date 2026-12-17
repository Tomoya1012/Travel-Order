package gov.lgu.hrmis.leave.application;
import gov.lgu.hrmis.leave.calculation.DeductionPreview;
import java.math.BigDecimal; import java.util.*;
public record ApplicationPreview(BigDecimal workingDays,DeductionPreview deduction,UUID clearanceId,List<String> blockers,List<String> warnings) {
 public boolean ready(){return blockers.isEmpty();}
}
