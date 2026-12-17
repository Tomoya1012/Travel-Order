package gov.lgu.hrmis.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999;
import gov.lgu.hrmis.security.FoundationActor;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.Clock;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/monthly-batches")
@PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class MonthlyBatchApiController {
    private static final BigDecimal ZERO = new BigDecimal("0.000");
    private final JdbcTemplate jdbc;
    private final CscPolicy1999 csc;
    private final FoundationActor actor;
    private final AuditService audit;
    private final ObjectMapper json;
    private final Clock clock;

    public MonthlyBatchApiController(JdbcTemplate jdbc, CscPolicy1999 csc, FoundationActor actor, AuditService audit, ObjectMapper json, Clock clock) {
        this.jdbc=jdbc; this.csc=csc; this.actor=actor; this.audit=audit; this.json=json; this.clock=clock;
    }

    @PostMapping("/preview")
    public BatchResponse preview(@RequestBody BatchRequest request) { return new BatchResponse(request.periodYm(), calculate(request)); }

    @PostMapping("/close")
    @Transactional
    public BatchResponse close(@RequestBody BatchRequest request) {
        YearMonth period = period(request.periodYm());
        if(period.isAfter(YearMonth.from(LocalDate.now(clock)))) throw new FoundationValidationException("Monthly batches cannot be closed for a future month.");
        UUID actorId = actor.requireAny(RoleCode.HR, RoleCode.SYSTEM_ADMIN);
        if (request.employees()==null || request.employees().isEmpty()) throw new FoundationValidationException("Select at least one employee.");
        request.employees().stream().map(EmployeeInput::employeeId).sorted().forEach(id ->
                jdbc.queryForObject("SELECT id FROM employees WHERE id=? FOR UPDATE", UUID.class, id));
        List<Map<String,Object>> calculated = calculate(request);
        String hash = digest(serialize(request).getBytes(StandardCharsets.UTF_8));
        List<Map<String,Object>> output = new ArrayList<>();
        for (int i=0;i<request.employees().size();i++) {
            EmployeeInput input=request.employees().get(i); Map<String,Object> row=calculated.get(i);
            if (!Boolean.TRUE.equals(row.get("eligible"))) { output.add(row); continue; }
            Map<String,Object> existing = jdbc.query("SELECT request_hash,result_json::text FROM leave_monthly_batch_posts WHERE employee_id=? AND period_ym=?",
                    rs -> rs.next() ? Map.of("hash",rs.getString(1),"result",rs.getString(2)) : null,
                    input.employeeId(), period.toString());
            if (existing != null) {
                if (!hash.equals(existing.get("hash"))) throw new FoundationValidationException("This employee and month were already closed with different attendance values.");
                @SuppressWarnings("unchecked") Map<String,Object> prior = readMap((String)existing.get("result"));
                prior.put("already_posted", true); prior.put("posted", false); output.add(prior); continue;
            }
            UUID vl=account(input.employeeId(),"VL"); UUID sl=account(input.employeeId(),"SL");
            lockAccount(vl); lockAccount(sl);
            LocalDate effective=period.atDay(1);
            BigDecimal credit=number(row.get("monthly_credit"));
            post(vl,"ACCRUAL",credit,effective,period+":ACCRUAL",input.remarks(),actorId);
            post(sl,"ACCRUAL",credit,effective,period+":ACCRUAL",input.remarks(),actorId);
            BigDecimal lwop=number(row.get("lwop_adjustment"));
            if (lwop.signum()!=0) {
                post(vl,lwop.signum()>0?"ADJUSTMENT_CREDIT":"ADJUSTMENT_DEBIT",lwop.abs(),effective,period+":LWOP",input.remarks(),actorId);
                post(sl,lwop.signum()>0?"ADJUSTMENT_CREDIT":"ADJUSTMENT_DEBIT",lwop.abs(),effective,period+":LWOP",input.remarks(),actorId);
            }
            BigDecimal tardy=number(row.get("tardiness_days"));
            BigDecimal undertime=number(row.get("undertime_days"));
            if(tardy.signum()>0) post(vl,"ADJUSTMENT_DEBIT",tardy,effective,period+":TARDINESS",input.remarks(),actorId);
            if(undertime.signum()>0) post(vl,"ADJUSTMENT_DEBIT",undertime,effective,period+":UNDERTIME",input.remarks(),actorId);
            Map<String,Object> posted=new LinkedHashMap<>(row); posted.put("posted",true); posted.put("already_posted",false);
            jdbc.update("INSERT INTO leave_monthly_batch_posts(employee_id,period_ym,request_hash,posted_by,result_json) VALUES(?,?,?,?,?::jsonb)",
                    input.employeeId(),period.toString(),hash,actorId,serialize(posted));
            audit.record(actorId,"EMPLOYEE",input.employeeId(),"MONTHLY_LEAVE_BATCH_POSTED",null,
                    Map.of("period_ym",period.toString(),"vl",row.get("vl_net_delta"),"sl",row.get("sl_net_delta")));
            output.add(posted);
        }
        return new BatchResponse(period.toString(),output);
    }

    private List<Map<String,Object>> calculate(BatchRequest request) {
        YearMonth p=period(request.periodYm()); LocalDate begin=p.atDay(1),end=p.atEndOfMonth();
        if (request.employees()==null || request.employees().isEmpty() || request.employees().size()>500) throw new FoundationValidationException("Select between 1 and 500 employees.");
        if (request.employees().stream().map(EmployeeInput::employeeId).distinct().count()!=request.employees().size()) throw new FoundationValidationException("An employee may appear only once in a monthly batch.");
        List<Map<String,Object>> rows=new ArrayList<>();
        for(EmployeeInput input:request.employees()) {
            Map<String,Object> employee=jdbc.query("SELECT id,employee_no,first_name,last_name,employment_status,date_hired,separation_date,active FROM employees WHERE id=?",
                    rs -> rs.next()?employeeInfo(rs):null,input.employeeId());
            if(employee==null||!Boolean.TRUE.equals(employee.get("active"))) throw new FoundationValidationException("An active employee was not found.");
            if("JOB_ORDER".equals(employee.get("status"))||"COS".equals(employee.get("status"))) { rows.add(ineligible(input,employee,"JO/COS employees do not receive automatic CSC standard accrual.")); continue; }
            if(employee.get("hired")==null) { rows.add(ineligible(input,employee,"Employee hire date is required for monthly accrual.")); continue; }
            LocalDate hired=((java.sql.Date)employee.get("hired")).toLocalDate();
            LocalDate separated=employee.get("separated")==null?end:((java.sql.Date)employee.get("separated")).toLocalDate();
            LocalDate activeStart=hired.isAfter(begin)?hired:begin, activeEnd=separated.isBefore(end)?separated:end;
            if(activeEnd.isBefore(activeStart)) { rows.add(ineligible(input,employee,"No active service days in this month.")); continue; }
            int activeDays=(int)java.time.temporal.ChronoUnit.DAYS.between(activeStart,activeEnd)+1;
            BigDecimal credit, adjustment=ZERO;
            if(activeStart.equals(begin)&&activeEnd.equals(end)) {
                credit=csc.monthly(1);
                BigDecimal lwop=input.lwopDays()==null?ZERO:input.lwopDays();
                BigDecimal present=new BigDecimal("30.00").subtract(lwop);
                adjustment=csc.tableIII(present,lwop).subtract(credit).setScale(3,RoundingMode.HALF_UP);
            } else {
                if(input.lwopDays()!=null&&input.lwopDays().signum()!=0) throw new FoundationValidationException("Partial-month service with LWOP requires HR manual review.");
                credit=csc.daily(activeDays);
            }
            BigDecimal tardy=attendance(input.tardinessMinutes()), undertime=attendance(input.undertimeMinutes());
            boolean posted=Boolean.TRUE.equals(jdbc.query("SELECT EXISTS(SELECT 1 FROM leave_monthly_batch_posts WHERE employee_id=? AND period_ym=?)",rs->rs.next()&&rs.getBoolean(1),input.employeeId(),p.toString()));
            Map<String,Object> row=new LinkedHashMap<>(); row.put("employee_id",input.employeeId());row.put("employee_no",employee.get("employee_no"));row.put("full_name",employee.get("name"));row.put("eligible",true);row.put("already_posted",posted);
            row.put("monthly_credit",wire(credit));row.put("lwop_adjustment",wire(adjustment));row.put("tardiness_days",wire(tardy));row.put("undertime_days",wire(undertime));
            row.put("vl_net_delta",wire(credit.add(adjustment).subtract(tardy).subtract(undertime)));row.put("sl_net_delta",wire(credit.add(adjustment)));row.put("reason",null); rows.add(row);
        }
        return rows;
    }
    private Map<String,Object> ineligible(EmployeeInput input,Map<String,Object> employee,String reason) { return new LinkedHashMap<>(Map.of("employee_id",input.employeeId(),"employee_no",employee.get("employee_no"),"full_name",employee.get("name"),"eligible",false,"reason",reason)); }
    private Map<String,Object> employeeInfo(java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String,Object> result=new LinkedHashMap<>(); result.put("id",rs.getObject("id"));result.put("employee_no",rs.getString("employee_no"));
        result.put("name",rs.getString("first_name")+" "+rs.getString("last_name"));result.put("status",rs.getString("employment_status"));
        result.put("hired",rs.getDate("date_hired"));result.put("separated",rs.getDate("separation_date"));result.put("active",rs.getBoolean("active"));return result;
    }
    private BigDecimal attendance(int total) {
        if(total<0) throw new FoundationValidationException("Attendance deduction minutes cannot be negative.");
        int whole=total/480,rem=total%480,hours=rem/60,minutes=rem%60;
        return csc.timeUnits(480).multiply(BigDecimal.valueOf(whole)).add(csc.timeUnits(hours*60+minutes)).setScale(3,RoundingMode.HALF_UP);
    }
    private UUID account(UUID employee,String code) { return jdbc.query("SELECT a.id FROM leave_accounts a JOIN leave_types t ON t.id=a.leave_type_id WHERE a.employee_id=? AND t.code=?",rs->rs.next()?rs.getObject(1,UUID.class):null,employee,code); }
    private void lockAccount(UUID id) { jdbc.queryForObject("SELECT a.id FROM leave_accounts a JOIN leave_account_posting_guards g ON g.leave_account_id=a.id WHERE a.id=? FOR UPDATE OF a,g",UUID.class,id); }
    private void post(UUID account,String type,BigDecimal amount,LocalDate date,String ref,String remarks,UUID user) {
        if(amount.signum()<=0)return;
        jdbc.update("INSERT INTO leave_transactions(leave_account_id,transaction_type,amount,effective_date,source,reference,created_by,remarks) VALUES(?,?,?,?,?,?,?,?)",
                account,type,amount.setScale(3,RoundingMode.HALF_UP),date,"MONTHLY_BATCH",ref,user,remarks==null||remarks.isBlank()?"Monthly leave accrual batch.":remarks.strip());
    }
    private static BigDecimal number(Object value) { return value==null?ZERO:new BigDecimal(value.toString()); }
    private static String wire(BigDecimal value) { return value.setScale(3,RoundingMode.HALF_UP).toPlainString(); }
    private static YearMonth period(String text) { try { return YearMonth.parse(text); } catch(Exception invalid) { throw new FoundationValidationException("Period must use YYYY-MM."); } }
    private static String digest(byte[] body) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body)); } catch(Exception e) { throw new IllegalStateException(e); } }
    private String serialize(Object value) { try { return json.writeValueAsString(value); } catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Unable to serialize batch result.",e); } }
    @SuppressWarnings("unchecked") private Map<String,Object> readMap(String value) { try { return json.readValue(value,Map.class); } catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Unable to read stored batch result.",e); } }
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class) public record EmployeeInput(UUID employeeId,BigDecimal lwopDays,int tardinessMinutes,int undertimeMinutes,String remarks) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class) public record BatchRequest(String periodYm,List<EmployeeInput> employees) {}
    public record BatchResponse(String period_ym,List<Map<String,Object>> rows) {}
}
