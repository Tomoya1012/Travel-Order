package gov.lgu.hrmis.leave.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import gov.lgu.hrmis.leave.calculation.LeaveDateRangeCalculation;

final class CalculationContinuity {
    static final String CHANGED="Calendar or schedule calculation facts changed since the signed submission. Finalization is blocked; HR must resolve the discrepancy under an approved policy. No automatic reapproval is available.";
    private CalculationContinuity(){}
    static boolean changed(ObjectMapper json,LeaveApplication a,LeaveDateRangeCalculation current){
        try{
            var submitted=json.readTree(a.calculationSnapshot).path("deduction").path("calculation");
            return !SubmissionReviewSnapshot.canonical(submitted).equals(SubmissionReviewSnapshot.canonical(json.valueToTree(current)));
        }catch(java.io.IOException|IllegalArgumentException e){return true;}
    }
}
