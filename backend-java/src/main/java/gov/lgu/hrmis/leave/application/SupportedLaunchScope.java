package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.leave.FoundationValidationException;
import java.math.BigDecimal;
import java.util.*;

/** Product capability gates, not new leave eligibility or reassignment policy. */
public final class SupportedLaunchScope {
    private SupportedLaunchScope(){}
    public static List<String> applicantBlockers(DetailKind detail,Commutation commutation){
        var blockers=new ArrayList<String>();
        return List.copyOf(blockers);
    }
    static void requireApproval(LeaveApplication application,BigDecimal unpaid,String particulars){
        var blockers=new ArrayList<>(applicantBlockers(application.detailKind,application.commutation));
        if(unpaid!=null)blockers.add("Section 7.C is derived at HR certification; approving authorities cannot enter a pay allocation.");
        if(particulars!=null&&!particulars.isBlank())blockers.add("Other approval particulars require an implemented HR policy before approval.");
        if(!blockers.isEmpty())throw new FoundationValidationException(String.join(" ",blockers));
    }
}
