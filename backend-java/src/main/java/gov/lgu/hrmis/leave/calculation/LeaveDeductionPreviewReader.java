package gov.lgu.hrmis.leave.calculation;
import gov.lgu.hrmis.leave.*; import gov.lgu.hrmis.leave.account.*; import gov.lgu.hrmis.leave.transaction.*;
import gov.lgu.hrmis.leave.type.*; import gov.lgu.hrmis.employee.repository.*;
import gov.lgu.hrmis.work.calculation.*; import gov.lgu.hrmis.organization.*;
import java.util.*; import java.time.*; import java.math.*;
import org.springframework.stereotype.Service; import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.*;
/** Shared deduction read path. Existing HR facade remains HR-only; self-service is restricted to the linked employee. */
@Service @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class LeaveDeductionPreviewReader {
 private final WorkingTimeEngine work; private final CscDeductionCalculator deductions; private final LeaveAccountRepository accounts;
 private final LeaveTypeRepository types; private final LeaveTransactionRepository ledger; private final EmployeeRepository employees; private final Clock clock;
 public LeaveDeductionPreviewReader(WorkingTimeEngine work,CscDeductionCalculator deductions,LeaveAccountRepository accounts,
 LeaveTypeRepository types,LeaveTransactionRepository ledger,EmployeeRepository employees,Clock clock) {
 this.work=work;this.deductions=deductions;this.accounts=accounts;this.types=types;this.ledger=ledger;this.employees=employees;this.clock=clock;
 }
 @PreAuthorize("hasRole('HR') or @leaveOwner.isOwn(#employeeId)")
 public BalanceSnapshot balance(UUID employeeId,String code) {
  var today=LocalDate.now(clock);var type=types.findByCode(code);
  var account=type.isEmpty()?Optional.<LeaveAccount>empty():accounts.findByEmployeeIdAndLeaveTypeId(employeeId,type.get().getId());
  if(account.isEmpty()) return new BalanceSnapshot(null,code,today,null,null);
  var a=account.get(); return new BalanceSnapshot(a.getId(),code,today,a.getOpeningAsOf(),ledger.balance(a.getId(),today));
 }
 @PreAuthorize("hasRole('HR') or @leaveOwner.isOwn(#employeeId)")
 public DeductionPreview deduction(UUID employeeId,UUID leaveTypeId,LocalDate start,LocalDate end,Map<LocalDate,PartialDay> partials,DeductionContext context,String version) {
  if(leaveTypeId==null) throw new FoundationValidationException("Select a leave type.");
  var employee=employees.findById(employeeId).orElseThrow(()->new MasterDataNotFoundException("Employee not found."));
  var type=types.findById(leaveTypeId).orElseThrow(()->new MasterDataNotFoundException("Leave type not found."));
  if(!type.isActive()||!type.isCreditBased()||!Set.of("VL","SL").contains(type.getCode())) throw new FoundationValidationException("This policy preview currently supports active credit-based VL and SL only.");
  var calculation=deductions.calculate(version,work.calculate(employeeId,start,end),partials,context);
  var balance=balance(employeeId,type.getCode());var warnings=new ArrayList<>(calculation.warnings()); BigDecimal projected=null;
  if(balance.currentBalance()==null) warnings.add("No verified opening account exists for "+type.getCode()+"; current and projected balances are unknown.");
  else if(start.isBefore(balance.openingAsOf())) warnings.add("The requested range predates the verified opening; a current-balance projection would be misleading.");
  else if(calculation.complete()) {
   projected=balance.currentBalance().subtract(calculation.chargeableUnits());
   if(projected.signum()<0) warnings.add("Insufficient credits: projected balance is negative. No automatic conversion, LWOP or posting is performed.");
  }
  return new DeductionPreview(employeeId,employee.getEmployeeNo()+" - "+employee.getLastName()+", "+employee.getFirstName(),type.getCode(),balance,calculation,projected,List.copyOf(warnings));
 }
}
