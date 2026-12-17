package gov.lgu.hrmis.leave.calculation;

import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.account.*;
import gov.lgu.hrmis.leave.type.*;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import gov.lgu.hrmis.work.calculation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
@PreAuthorize("hasRole('HR')")
public class LeaveCalculationService {
    private final WorkingTimeCalculator work;
    private final CscDeductionCalculator deductions;
    private final CscAccrualCalculator accruals;
    private final LeaveCreditService credits;
    private final LeaveAccountRepository accounts;
    private final LeaveTypeRepository types;
    private final EmployeeRepository employees;
    private final Clock clock;
    private final LeaveDeductionPreviewReader reader;
    public LeaveCalculationService(WorkingTimeCalculator work,CscDeductionCalculator deductions,CscAccrualCalculator accruals,
            LeaveCreditService credits,LeaveAccountRepository accounts,LeaveTypeRepository types,EmployeeRepository employees,Clock clock,LeaveDeductionPreviewReader reader) {
        this.work=work;this.deductions=deductions;this.accruals=accruals;this.credits=credits;this.accounts=accounts;this.types=types;this.employees=employees;this.clock=clock;this.reader=reader;
    }
    public DeductionPreview deduction(UUID employeeId,UUID leaveTypeId,LocalDate start,LocalDate end,Map<LocalDate,PartialDay> partials,DeductionContext context,String version) {
        return reader.deduction(employeeId,leaveTypeId,start,end,partials,context,version);
    }
    public AccrualPreview accrual(UUID employeeId,VerifiedServiceFacts service,String version) {
        String employee=employeeLabel(employeeId);
        var calculated=accruals.calculate(version,service);
        var scheduleFacts=work.calculate(employeeId,service.startDate(),service.endDate());
        var vl=balance(employeeId,"VL");var sl=balance(employeeId,"SL");
        List<String> warnings=new ArrayList<>(calculated.warnings());
        warnings.addAll(scheduleFacts.warnings());
        boolean mayProject=calculated.complete();
        if(service.endDate().isAfter(LocalDate.now(clock))) {
            warnings.add("Future actual service cannot yet be verified. No accrual projection is available.");mayProject=false;
        }
        if(!scheduleFacts.warnings().isEmpty()) mayProject=false;
        if(scheduleFacts.perDateBreakdown().stream().anyMatch(d->d.schedule()!=null&&d.schedule().kind()==gov.lgu.hrmis.work.schedule.ScheduleKind.UNCONFIRMED)) {
            warnings.add("An effective schedule is unconfirmed; HR must establish the applicable regime.");mayProject=false;
        }
        for(var balance:List.of(vl,sl)) {
            if(balance.currentBalance()==null) { warnings.add("Missing verified "+balance.leaveCode()+" opening; no projection can be made.");mayProject=false; }
            else if(!service.startDate().isAfter(balance.openingAsOf())) {
                warnings.add("Service period overlaps the "+balance.leaveCode()+" verified opening. Historical accrual is not reconstructed or added again.");mayProject=false;
            } else if(credits.ledger(balance.accountId()).stream().anyMatch(t->t.type()==gov.lgu.hrmis.leave.transaction.TransactionType.ACCRUAL
                    &&!t.effectiveDate().isBefore(service.startDate())&&!t.effectiveDate().isAfter(service.endDate()))) {
                warnings.add("An accrual is already posted during this period. Reconcile it before projecting another credit.");mayProject=false;
            }
        }
        if(mayProject) warnings.add("Preview only: supplied service facts must be reconciled against all already-posted credits before any later posting.");
        return new AccrualPreview(employeeId,employee,vl,sl,calculated,
            mayProject?vl.currentBalance().add(calculated.vacationEarned()):null,
            mayProject?sl.currentBalance().add(calculated.sickEarned()):null,scheduleFacts,List.copyOf(warnings));
    }
    private BalanceSnapshot balance(UUID employeeId,String code) {
        var date=LocalDate.now(clock);
        var type=types.findByCode(code);
        if(type.isEmpty()) return new BalanceSnapshot(null,code,date,null,null);
        var account=accounts.findByEmployeeIdAndLeaveTypeId(employeeId,type.get().getId());
        if(account.isEmpty()) return new BalanceSnapshot(null,code,date,null,null);
        var a=account.get();
        return new BalanceSnapshot(a.getId(),code,date,a.getOpeningAsOf(),credits.balance(a.getId(),date));
    }
    private String employeeLabel(UUID id) {
        if(id==null) throw new FoundationValidationException("Select an employee.");
        var e=employees.findById(id).orElseThrow(()->new MasterDataNotFoundException("Employee not found."));
        return e.getEmployeeNo()+" - "+e.getLastName()+", "+e.getFirstName();
    }
}
