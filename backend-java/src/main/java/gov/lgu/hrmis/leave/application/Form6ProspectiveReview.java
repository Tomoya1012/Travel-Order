package gov.lgu.hrmis.leave.application;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record Form6ProspectiveReview(String agencyName,String chargedAccount,Map<String,Balance> balances) {
    public record Balance(UUID accountId,BigDecimal before,BigDecimal charge,BigDecimal after){public boolean known(){return before!=null;}}
}
