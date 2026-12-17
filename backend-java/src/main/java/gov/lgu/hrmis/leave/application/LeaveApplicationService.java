package gov.lgu.hrmis.leave.application;
import gov.lgu.hrmis.leave.*; import gov.lgu.hrmis.leave.calculation.*; import gov.lgu.hrmis.leave.calculation.policy.*;
import gov.lgu.hrmis.leave.type.*; import gov.lgu.hrmis.work.calculation.*; import gov.lgu.hrmis.organization.*;
import gov.lgu.hrmis.audit.*; import gov.lgu.hrmis.identity.entity.*;
import java.util.*; import java.time.*; import java.time.temporal.ChronoUnit; import java.math.*;
import jakarta.validation.*; import org.springframework.stereotype.Service;
import org.springframework.security.access.prepost.PreAuthorize; import org.springframework.transaction.annotation.*;
@Service @PreAuthorize("hasRole('EMPLOYEE')") @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class LeaveApplicationService {
 @org.springframework.beans.factory.annotation.Autowired private SupportingDocumentEvidence supporting;
 @org.springframework.beans.factory.annotation.Autowired private LeaveIntakeAvailability availability;
 private final LeaveOwner owner; private final LeaveApplicationRepository applications; private final LeaveTypeRepository types;
 private final LeaveDeductionPreviewReader calculator; private final IntakeReadinessService readiness; private final AuditService audit;
 @org.springframework.beans.factory.annotation.Autowired private com.fasterxml.jackson.databind.ObjectMapper json;
 @org.springframework.beans.factory.annotation.Autowired private LeaveAbsenceConflicts absenceConflicts;
 private final Validator validator; private final Clock clock;
 public LeaveApplicationService(LeaveOwner owner,LeaveApplicationRepository applications,LeaveTypeRepository types,
 LeaveDeductionPreviewReader calculator,IntakeReadinessService readiness,AuditService audit,Validator validator,Clock clock) {
 this.owner=owner;this.applications=applications;this.types=types;this.calculator=calculator;this.readiness=readiness;this.audit=audit;this.validator=validator;this.clock=clock;
 }
 public List<LeaveApplication> list(){return applications.findAllByEmployeeIdOrderByCreatedAtDescIdDesc(owner.current().getEmployee().getId());}
 public LeaveApplication get(UUID id){return applications.findByIdAndEmployeeId(id,owner.current().getEmployee().getId()).orElseThrow(()->new MasterDataNotFoundException("Application not found."));}
 public List<LeaveTypeOption> types(){owner.current();return types.findAll().stream().filter(t->t.isActive()&&t.isCreditBased()&&Set.of("VL","SL").contains(t.getCode())).map(t->new LeaveTypeOption(t.getId(),t.getCode(),t.getName())).toList();}
 public record LeaveTypeOption(UUID id,String code,String name){}
 public List<LeaveTypeOption> availableTypes(){
  if(!availability.canCreate())return List.of();
  var employee=owner.current().getEmployee().getId();
  return types().stream().filter(t->{var b=calculator.balance(employee,t.code());return b.currentBalance()!=null&&b.currentBalance().signum()>=0&&!b.openingAsOf().isAfter(LocalDate.now(clock));}).toList();
 }
 public Map<String,List<String>> requiredDocuments(){var result=new LinkedHashMap<String,List<String>>();for(var type:availableTypes())result.put(type.id().toString(),supporting.requiredFor(type.code()));return result;}
 public List<BalanceSnapshot> balances(){var id=owner.current().getEmployee().getId();return List.of(calculator.balance(id,"VL"),calculator.balance(id,"SL"));}
 public EmployeeFacts employeeFacts(){return EmployeeFacts.from(owner.current().getEmployee());}
 public record EmployeeFacts(String employeeNo,String firstName,String lastName,String middleName,String suffix,String department,String position,BigDecimal salary) {
  public static EmployeeFacts from(gov.lgu.hrmis.employee.entity.Employee e){return new EmployeeFacts(e.getEmployeeNo(),e.getFirstName(),e.getLastName(),e.getMiddleName(),e.getSuffix(),e.getDepartment().getName(),e.getPosition().getTitle(),e.getSalary());}
 }
 @Transactional
 public UUID save(UUID id,ApplicationForm form) {
  var actor=owner.lock();validateDraft(form);
  var a=id==null?new LeaveApplication():applications.lockOwned(id,actor.getEmployee().getId()).orElseThrow(()->new MasterDataNotFoundException("Application not found."));
  editable(a,form.getVersion(),id!=null);
  if(id==null){a.employeeId=actor.getEmployee().getId();a.createdBy=actor.getId();a.reference="LA-"+UUID.randomUUID().toString().replace("-","").toUpperCase(Locale.ROOT);}
  a.leaveTypeId=form.getLeaveTypeId();a.startDate=form.getStartDate();a.endDate=form.getEndDate();a.detailKind=form.getDetailKind();
  a.location=form.getLocation();a.illness=form.getIllness();a.remarks=form.getRemarks();a.commutation=form.getCommutation();a.partialDate=form.getPartialDate();a.partialFraction=form.getPartialFraction();
  applications.saveAndFlush(a);
  audit.record(actor.getId(),"LEAVE_APPLICATION",a.getId(),id==null?"DRAFT_CREATED":"DRAFT_UPDATED",null,Map.of("reference",a.reference,"version",a.version));
  return a.getId();
 }
 @Transactional public void delete(UUID id,long version){
  var actor=owner.lock();var a=applications.lockOwned(id,actor.getEmployee().getId()).orElseThrow(()->new MasterDataNotFoundException("Application not found."));
   if(a.status!=ApplicationStatus.DRAFT)throw new MasterDataConflictException("Submission history cannot be deleted.");
   if(supporting.hasDocuments(id))throw new MasterDataConflictException("A draft with retained supporting evidence cannot be deleted. Contact HR about retention.");
  editable(a,version,true);audit.record(actor.getId(),"LEAVE_APPLICATION",id,"DRAFT_DELETED",Map.of("reference",a.reference),null);applications.delete(a);applications.flush();
 }
 static void editable(LeaveApplication a,Long version,boolean checkVersion){
  if(!a.isEditable())throw new MasterDataConflictException("Submitted applications cannot be edited or deleted.");
  if(checkVersion&&(version==null||version!=a.version))throw new MasterDataConflictException("Draft changed. Reload it before continuing.");
 }
 void validateDraft(ApplicationForm f){
  var errors=validator.validate(f);if(!errors.isEmpty())throw new ConstraintViolationException(errors);
  if(f.getLeaveTypeId()!=null) supported(f.getLeaveTypeId());
  if(f.getStartDate()!=null&&f.getEndDate()!=null) WorkingTimeCalculator.validateRange(f.getStartDate(),f.getEndDate());
  if((f.getPartialDate()==null)!=(f.getPartialFraction()==null))throw new FoundationValidationException("Supply both partial date and half/full-day fraction.");
  if(f.getPartialDate()!=null){
   if(f.getStartDate()==null||f.getEndDate()==null||f.getPartialDate().isBefore(f.getStartDate())||f.getPartialDate().isAfter(f.getEndDate())
    ||!(f.getPartialFraction().compareTo(new BigDecimal("0.500"))==0||f.getPartialFraction().compareTo(BigDecimal.ONE)==0))
    throw new FoundationValidationException("Partial date must be within the range and use 0.500 or 1.000.");
  }
 }
 private LeaveType supported(UUID id){
  var type=types.findById(id).orElseThrow(()->new FoundationValidationException("Leave type not found."));
  if(!type.isActive()||!type.isCreditBased()||!Set.of("VL","SL").contains(type.getCode())) throw new FoundationValidationException("Select an active Vacation or Sick Leave type.");
  return type;
 }
 public ApplicationPreview preview(UUID id){var a=get(id);if(a.isEditable())return calculate(a);try{return json.readValue(a.calculationSnapshot,ApplicationPreview.class);}catch(java.io.IOException e){throw new IllegalStateException("Stored calculation cannot be read.",e);}}
 ApplicationPreview calculate(LeaveApplication a){
  var employee=owner.current().getEmployee();var blockers=new ArrayList<String>();var warnings=new ArrayList<String>();
  if(a.leaveTypeId==null||a.startDate==null||a.endDate==null) return new ApplicationPreview(null,null,null,List.of("Select a leave type and inclusive dates."),List.of());
   blockers.addAll(supporting.blockers(a,false));
   if(absenceConflicts.exists(employee.getId(),a.getId(),a.startDate,a.endDate))blockers.add(LeaveAbsenceConflicts.MESSAGE);
  var type=supported(a.leaveTypeId);var clearance=readiness.applicable(employee.getId(),a.startDate,a.endDate);
  if(clearance==null)blockers.add("HR must verify your ordinary VL/SL eligibility, holiday treatment and calendar coverage for these dates.");
  var partials=a.partialDate==null?Map.<LocalDate,PartialDay>of():Map.of(a.partialDate,new PartialDay(a.partialFraction,null));
  var deduction=calculator.deduction(employee.getId(),a.leaveTypeId,a.startDate,a.endDate,partials,new DeductionContext(clearance!=null,clearance!=null,clearance!=null),CscPolicy1999.VERSION);
  warnings.addAll(deduction.warnings());
  if(!deduction.calculation().complete()||deduction.projectedBalance()==null)blockers.add("The calculation is incomplete. Ask HR to resolve missing schedule or balance information.");
  if(deduction.projectedBalance()!=null&&deduction.projectedBalance().signum()<0)warnings.add("Current credits do not cover the full charge. HR certification will derive all days without pay if the certified balance remains insufficient; no credits will be deducted.");
  BigDecimal working=BigDecimal.ZERO.setScale(3);
  for(var d:deduction.calculation().perDateBreakdown())if(d.classification()==WorkDateClassification.WORKING_DAY)
   working=working.add(d.date().equals(a.partialDate)?a.partialFraction:BigDecimal.ONE);
  if(working.signum()==0)blockers.add("The request contains no scheduled working days.");
  if(a.commutation==null)blockers.add("Select whether commutation is requested.");
  blockers.addAll(SupportedLaunchScope.applicantBlockers(a.detailKind,a.commutation));
  if(type.getCode().equals("VL")){
   if(a.detailKind!=DetailKind.WITHIN_PHILIPPINES&&a.detailKind!=DetailKind.ABROAD)blockers.add("Vacation Leave requires a within-Philippines or abroad selection.");
   if(a.location==null||a.location.isBlank())blockers.add("Specify the Vacation Leave location.");
   if(a.illness!=null&&!a.illness.isBlank())blockers.add("Remove sick-leave illness details from this Vacation Leave draft.");
   if(a.startDate.isBefore(LocalDate.now(clock).plusDays(5)))warnings.add("The form asks for Vacation Leave filing five days in advance whenever possible.");
  } else {
   if(a.detailKind!=DetailKind.IN_HOSPITAL&&a.detailKind!=DetailKind.OUT_PATIENT)blockers.add("Sick Leave requires in-hospital or out-patient details.");
   if(a.illness==null||a.illness.isBlank())blockers.add("Specify the illness for Sick Leave.");
   if(a.location!=null&&!a.location.isBlank())blockers.add("Remove Vacation Leave location details from this Sick Leave draft.");
   // Medical certificate/affidavit requirements use the existing configurable intake rules.
  }
  if(ChronoUnit.DAYS.between(a.startDate,a.endDate)+1>LeaveIntakeAvailability.MAX_CALENDAR_DAYS)blockers.add("Choose dates within the offered range of 1–29 calendar days.");
  if(employee.getSalary()==null)blockers.add("Ask HR to complete your salary record for Form 6 before submission.");
  return new ApplicationPreview(working,deduction,clearance,List.copyOf(blockers),List.copyOf(warnings));
 }
}
