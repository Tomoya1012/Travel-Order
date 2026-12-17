package gov.lgu.hrmis.leave.calculation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
public record BalanceSnapshot(UUID accountId,String leaveCode,LocalDate balanceAsOf,LocalDate openingAsOf,BigDecimal currentBalance) {}
