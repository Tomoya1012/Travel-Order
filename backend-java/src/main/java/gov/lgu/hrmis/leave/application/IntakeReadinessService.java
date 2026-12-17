package gov.lgu.hrmis.leave.application;
import gov.lgu.hrmis.audit.*; import gov.lgu.hrmis.security.*; import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.leave.*; import gov.lgu.hrmis.employee.repository.*;
import gov.lgu.hrmis.work.calendar.*; import gov.lgu.hrmis.work.calculation.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*; import java.time.*; import java.time.temporal.TemporalAdjusters;
import org.springframework.jdbc.core.JdbcTemplate; import org.springframework.stereotype.Service;
import org.springframework.security.access.prepost.PreAuthorize; import org.springframework.transaction.annotation.*;
@Service @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class IntakeReadinessService {
 private final JdbcTemplate jdbc; private final OfficialCalendarRepository calendar; private final ObjectMapper json;
 private final FoundationActor actor; private final AuditService audit; private final EmployeeRepository employees;
 public IntakeReadinessService(JdbcTemplate jdbc,OfficialCalendarRepository calendar,ObjectMapper json,FoundationActor actor,AuditService audit,EmployeeRepository employees) {
 this.jdbc=jdbc;this.calendar=calendar;this.json=json;this.actor=actor;this.audit=audit;this.employees=employees;
 }
 @PreAuthorize("hasRole('HR')") @Transactional
 public UUID verify(UUID employeeId,LocalDate start,LocalDate end,String reference,boolean confirmed) {
  var hr=actor.require(RoleCode.HR); WorkingTimeCalculator.validateRange(start,end);
  if(!confirmed||reference==null||reference.isBlank()||reference.length()>200||employeeId==null||!employees.existsById(employeeId))
   throw new FoundationValidationException("HR must select an employee, confirm ordinary VL/SL eligibility and holiday treatment, verify calendar coverage, and record its source.");
  UUID id=UUID.randomUUID();
  jdbc.update("INSERT INTO leave_intake_clearances(id,employee_id,valid_from,valid_to,calendar_hash,source_reference,verified_by) VALUES(?,?,?,?,?,?,?)",
   id,employeeId,start,end,calendarHash(start,end),reference.strip(),hr);
  audit.record(hr,"LEAVE_INTAKE_CLEARANCE",id,"VERIFIED",null,Map.of("employeeId",employeeId,"from",start.toString(),"through",end.toString(),"reference",reference.strip()));
  return id;
 }
 @PreAuthorize("hasRole('HR')") @Transactional
 public void revoke(UUID id) {
  var hr=actor.require(RoleCode.HR);
  if(jdbc.update("UPDATE leave_intake_clearances SET active=false WHERE id=? AND active",id)!=1) throw new FoundationValidationException("Active readiness record not found.");
  audit.record(hr,"LEAVE_INTAKE_CLEARANCE",id,"REVOKED",null,Map.of("active",false));
 }
 @PreAuthorize("hasRole('HR')") public List<Map<String,Object>> list(){return jdbc.queryForList("SELECT c.*,e.employee_no FROM leave_intake_clearances c JOIN employees e ON e.id=c.employee_id ORDER BY c.created_at DESC,c.id");}
 @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN') or @leaveOwner.isOwn(#employeeId)")
 public UUID applicable(UUID employeeId,LocalDate start,LocalDate end) {
  if(start==null||end==null)return null;
  var found=jdbc.queryForList("SELECT * FROM leave_intake_clearances WHERE employee_id=? AND active AND valid_from<=? AND valid_to>=? ORDER BY created_at DESC,id",employeeId,start,end);
  for(var c:found) {
   var from=((java.sql.Date)c.get("valid_from")).toLocalDate();var through=((java.sql.Date)c.get("valid_to")).toLocalDate();
   if(c.get("calendar_hash").equals(calendarHash(from,through))) return (UUID)c.get("id");
  }
  return null;
 }
 private String calendarHash(LocalDate start,LocalDate end) {
  try {
   var entries=calendar.findAllByActiveTrueAndDateBetweenOrderByDateAscScopeAsc(
    start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),end.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)));
   return SignatureImage.hash(json.writeValueAsBytes(entries.stream().map(CalendarDayView::from).toList()));
  } catch(java.io.IOException e){throw new IllegalStateException(e);}
 }
}
