package gov.lgu.hrmis.leave.account;
import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
public record LeaveAccountView(UUID id, String employeeLabel, String leaveType, BigDecimal openingBalance, LocalDate openingAsOf, UUID verifiedBy, String verifierLabel, Instant verifiedAt, BigDecimal balance) {}
