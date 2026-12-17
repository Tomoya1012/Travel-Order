package gov.lgu.hrmis.leave.account;
import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.employee.dto.AssignmentOption;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.transaction.*;
import gov.lgu.hrmis.leave.type.*;
import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.security.FoundationActor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
@Service @Validated @Transactional(readOnly=true) @PreAuthorize("hasRole('HR')")
public class LeaveCreditService {
    private final LeaveAccountRepository accounts;
    private final LeaveTransactionRepository transactions;
    private final LeaveTypeRepository types;
    private final EmployeeRepository employees;
    private final EntityManager entityManager;
    private final AuditService audit;
    private final FoundationActor actor;
    private final java.time.Clock clock;
    private final gov.lgu.hrmis.identity.repository.UserAccountRepository users;
    public LeaveCreditService(LeaveAccountRepository accounts,LeaveTransactionRepository transactions,LeaveTypeRepository types,
            EmployeeRepository employees,EntityManager entityManager,AuditService audit,FoundationActor actor,
            gov.lgu.hrmis.identity.repository.UserAccountRepository users, java.time.Clock clock) {
        this.accounts=accounts;this.transactions=transactions;this.types=types;this.employees=employees;
        this.entityManager=entityManager;this.audit=audit;this.actor=actor;this.users=users;
        this.clock=clock;
    }
    public List<LeaveAccountView> list() { return accounts.findAll().stream().map(this::view).sorted(Comparator.comparing(LeaveAccountView::employeeLabel).thenComparing(LeaveAccountView::leaveType)).toList(); }
    public LeaveAccountView get(@NotNull UUID id) { return view(find(id)); }
    public List<TransactionView> ledger(@NotNull UUID id) {
        find(id);
        return transactions.findAllByLeaveAccountIdOrderByEffectiveDateAscCreatedAtAscIdAsc(id).stream()
            .map(t->TransactionView.from(t,users.findById(t.getCreatedBy()).orElseThrow().getUsername(),
                t.getCompensatesId()==null?null:transactions.findById(t.getCompensatesId()).orElseThrow().getReference())).toList();
    }
    public BigDecimal balance(@NotNull UUID id,@NotNull LocalDate asOf) { find(id);return transactions.balance(id,asOf).setScale(3); }
    public List<AssignmentOption> employeeOptions() {
        return employees.findAllByOrderByLastNameAscFirstNameAscEmployeeNoAsc().stream().filter(e->e.isActive())
            .map(e->new AssignmentOption(e.getId(),e.getEmployeeNo()+" - "+e.getLastName()+", "+e.getFirstName(),true)).toList();
    }
    public List<LeaveTypeView> typeOptions() { return types.findAllByOrderByCodeAsc().stream().filter(t->t.isActive()&&t.isCreditBased()).map(LeaveTypeView::from).toList(); }
    @Transactional
    public UUID initialize(@NotNull @Valid OpeningBalanceForm form) {
        UUID verifier=actor.require(RoleCode.HR);
        requirePastOrToday(form.getEffectiveDate());
        var employee=entityManager.find(gov.lgu.hrmis.employee.entity.Employee.class,form.getEmployeeId(),LockModeType.PESSIMISTIC_WRITE);
        if (employee==null || !employee.isActive()) throw new FoundationValidationException("Select an active employee.");
        var type=types.lockById(form.getLeaveTypeId()).orElseThrow(()->new FoundationValidationException("Select a leave type."));
        if (!type.isActive() || !type.isCreditBased()) throw new FoundationValidationException("Select an active credit-based leave type.");
        var existing=accounts.findByEmployeeIdAndLeaveTypeId(form.getEmployeeId(),form.getLeaveTypeId());
        if (existing.isPresent()) {
            var account=existing.get();
            var duplicate=transactions.findByLeaveAccountIdAndSourceAndReference(account.getId(),form.getSource(),form.getReference());
            if (duplicate.isPresent() && same(duplicate.get(),TransactionType.OPENING_BALANCE,form.getAmount(),form.getEffectiveDate(),form.getRemarks(),null)) return account.getId();
            throw new MasterDataConflictException("This employee already has a verified opening for this leave type. Use an adjustment to correct it.");
        }
        var account=accounts.saveAndFlush(new LeaveAccount(form.getEmployeeId(),form.getLeaveTypeId(),form.getAmount().setScale(3),form.getEffectiveDate(),verifier));
        var transaction=transactions.saveAndFlush(new LeaveTransaction(account.getId(),TransactionType.OPENING_BALANCE,form.getAmount().setScale(3),
            form.getEffectiveDate(),form.getSource(),form.getReference(),verifier,form.getRemarks(),null));
        audit.record(verifier,"LEAVE_ACCOUNT",account.getId(),"OPENING_BALANCE_CREATED",null,
            Map.of("employeeId",form.getEmployeeId(),"leaveTypeId",form.getLeaveTypeId(),"amount",form.getAmount(),"asOf",form.getEffectiveDate().toString(),
                "verifiedBy",verifier,"verifiedAt",account.getVerifiedAt().toString(),"transactionId",transaction.getId(),"source",form.getSource(),"reference",form.getReference()));
        return account.getId();
    }
    @Transactional
    public UUID adjust(@NotNull UUID id,@NotNull @Valid AdjustmentForm form) {
        UUID creator=actor.require(RoleCode.HR);
        if (form.getType()!=TransactionType.ADJUSTMENT_CREDIT && form.getType()!=TransactionType.ADJUSTMENT_DEBIT) {
            throw new FoundationValidationException("Only manual credit or debit adjustments can be posted here.");
        }
        requirePastOrToday(form.getEffectiveDate());
        var account=accounts.lockById(id).orElseThrow(()->new MasterDataNotFoundException("Leave account not found."));
        var duplicate=transactions.findByLeaveAccountIdAndSourceAndReference(id,"MANUAL_ADJUSTMENT",form.getReference());
        if (duplicate.isPresent()) {
            if (same(duplicate.get(),form.getType(),form.getAmount(),form.getEffectiveDate(),form.getRemarks(),form.getCompensatesId())) return duplicate.get().getId();
            throw new MasterDataConflictException("This reference has already been used with different transaction details.");
        }
        if (form.getEffectiveDate().isBefore(account.getOpeningAsOf())) throw new FoundationValidationException("Adjustment cannot predate the verified opening.");
        if (form.getCompensatesId()!=null) {
            var original=transactions.findById(form.getCompensatesId()).orElseThrow(()->new FoundationValidationException("Original transaction not found."));
            if (!original.getLeaveAccountId().equals(id) || original.getTransactionType().debit()==form.getType().debit()
                    || form.getEffectiveDate().isBefore(original.getEffectiveDate())) throw new FoundationValidationException("Choose an earlier transaction on this account with the opposite credit/debit direction.");
        }
        var before=transactions.balance(id,LocalDate.now(clock));
        var transaction=transactions.saveAndFlush(new LeaveTransaction(id,form.getType(),form.getAmount().setScale(3),
            form.getEffectiveDate(),"MANUAL_ADJUSTMENT",form.getReference(),creator,form.getRemarks(),form.getCompensatesId()));
        var details=new LinkedHashMap<String,Object>();
        details.put("transactionId",transaction.getId());details.put("type",form.getType().name());details.put("amount",form.getAmount());
        details.put("effectiveDate",form.getEffectiveDate().toString());details.put("source","MANUAL_ADJUSTMENT");details.put("reference",form.getReference());
        details.put("remarks",form.getRemarks());details.put("compensatesId",form.getCompensatesId());details.put("balance",transactions.balance(id,LocalDate.now(clock)));
        audit.record(creator,"LEAVE_ACCOUNT",id,"CREDIT_ADJUSTMENT",Map.of("balance",before),details);
        return transaction.getId();
    }
    /** Only usable inside the certification transaction; V14 requires matching finalization evidence at commit. */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public DeductionPosting finalizeDeduction(UUID applicationId,UUID accountId,UUID employeeId,UUID typeId,BigDecimal charge) {
        UUID creator=actor.require(RoleCode.HR);
        accounts.lockForPosting(accountId).orElseThrow(()->new FoundationValidationException("Verified leave account not found."));
        var account=accounts.findById(accountId).orElseThrow(()->new FoundationValidationException("Verified leave account not found."));
        if(!account.getEmployeeId().equals(employeeId)||!account.getLeaveTypeId().equals(typeId))
            throw new FoundationValidationException("Leave account does not match the application employee and type.");
        if(charge==null||charge.signum()<=0||charge.scale()>3)throw new FoundationValidationException("A positive exact certified charge is required.");
        String reference=applicationId.toString();
        if(transactions.findByLeaveAccountIdAndSourceAndReference(accountId,"HR_FINALIZATION",reference).isPresent())
            throw new MasterDataConflictException("This application already has a deduction.");
        var today=LocalDate.now(clock);
        if(today.isBefore(account.getOpeningAsOf()))throw new FoundationValidationException("Opening balance is not yet effective.");
        var before=transactions.balance(accountId,today).setScale(3);
        if(before.compareTo(charge)<0)throw new FoundationValidationException("Insufficient current credits. HR policy confirmation is required; no unpaid conversion is made.");
        var posted=transactions.saveAndFlush(new LeaveTransaction(accountId,TransactionType.DEDUCTION,charge.setScale(3),today,
            "HR_FINALIZATION",reference,creator,null,null));
        audit.record(creator,"LEAVE_ACCOUNT",accountId,"FINALIZATION_DEDUCTION",Map.of("balance",before),
            Map.of("applicationId",applicationId,"transactionId",posted.getId(),"charge",charge,"balance",before.subtract(charge)));
        return new DeductionPosting(posted.getId(),before,before.subtract(charge),today);
    }
    public record DeductionPosting(UUID transactionId,BigDecimal before,BigDecimal after,LocalDate effectiveDate) {}
    private boolean same(LeaveTransaction t,TransactionType type,BigDecimal amount,LocalDate date,String remarks,UUID compensates) {
        return t.getTransactionType()==type&&t.getAmount().compareTo(amount)==0&&t.getEffectiveDate().equals(date)
            &&Objects.equals(t.getRemarks(),remarks)&&Objects.equals(t.getCompensatesId(),compensates);
    }
    private void requirePastOrToday(LocalDate date) { if (date.isAfter(LocalDate.now(clock))) throw new FoundationValidationException("Use an effective date on or before today."); }
    private LeaveAccount find(UUID id) { return accounts.findById(id).orElseThrow(()->new MasterDataNotFoundException("Leave account not found.")); }
    private LeaveAccountView view(LeaveAccount a) {
        var e=employees.findById(a.getEmployeeId()).orElseThrow();
        var t=types.findById(a.getLeaveTypeId()).orElseThrow();
        return new LeaveAccountView(a.getId(),e.getEmployeeNo()+" - "+e.getLastName()+", "+e.getFirstName(),t.getCode()+" - "+t.getName(),
            a.getOpeningBalance(),a.getOpeningAsOf(),a.getVerifiedBy(),users.findById(a.getVerifiedBy()).orElseThrow().getUsername(),a.getVerifiedAt(),transactions.balance(a.getId(),LocalDate.now(clock)).setScale(3));
    }
}
