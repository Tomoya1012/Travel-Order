package gov.lgu.hrmis.api;

import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.leave.application.LeaveApplicationRepository;
import gov.lgu.hrmis.leave.account.LeaveAccountRepository;
import gov.lgu.hrmis.security.AccountPrincipal;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class LeaveReadApiController {
    private static final Pattern FORMULA = Pattern.compile("^[\\s\\x00-\\x1f]*[=+\\-@].*");
    private static final String ACTIVE_HEAD = "(SELECT u.employee_id FROM signing_authorities s JOIN user_accounts u ON u.id=s.user_id "
            + "WHERE s.department_id=d.id AND s.authority_type='DEPARTMENT_HEAD' AND s.active AND s.effective_from<=current_date "
            + "AND (s.effective_to IS NULL OR s.effective_to>=current_date) ORDER BY s.effective_from DESC,s.id LIMIT 1)";
    private final JdbcTemplate jdbc;
    private final UserAccountRepository accounts;
    private final LeaveApplicationRepository applications;
    private final LeaveAccountRepository leaveAccounts;

    public LeaveReadApiController(JdbcTemplate jdbc, UserAccountRepository accounts,
            LeaveApplicationRepository applications, LeaveAccountRepository leaveAccounts) {
        this.jdbc=jdbc;this.accounts=accounts;this.applications=applications;this.leaveAccounts=leaveAccounts;
    }

    @GetMapping("/employees")
    public List<Map<String,Object>> employees() {
        UUID user=userId();
        if (role("HR")||role("SYSTEM_ADMIN")) return jdbc.query("SELECT e.*,d.name AS department_name,p.title AS position_title FROM employees e JOIN departments d ON d.id=e.department_id JOIN positions p ON p.id=e.position_id ORDER BY e.last_name,e.first_name,e.employee_no",(rs,n)->employee(rs),new Object[]{});
        UUID employee=employeeId(user);
        if (employee==null) return List.of();
        if (role("DEPARTMENT_HEAD")) return jdbc.query("SELECT e.*,d.name AS department_name,p.title AS position_title FROM employees e JOIN departments d ON d.id=e.department_id JOIN positions p ON p.id=e.position_id WHERE e.department_id IN (SELECT department_id FROM signing_authorities WHERE user_id=? AND authority_type='DEPARTMENT_HEAD' AND active AND effective_from<=current_date AND (effective_to IS NULL OR effective_to>=current_date)) ORDER BY e.last_name,e.first_name,e.employee_no",(rs,n)->employee(rs),user);
        return jdbc.query("SELECT e.*,d.name AS department_name,p.title AS position_title FROM employees e JOIN departments d ON d.id=e.department_id JOIN positions p ON p.id=e.position_id WHERE e.id=?",(rs,n)->employee(rs),employee);
    }

    @GetMapping("/departments")
    public List<Map<String,Object>> departments() {
        if(role("HR")||role("SYSTEM_ADMIN")) return jdbc.query("SELECT d.id,d.code,d.name,d.active,"+ACTIVE_HEAD+" AS head_employee_id FROM departments d ORDER BY d.name,d.code",(rs,n)->department(rs),new Object[]{});
        UUID id=employeeId(userId()); if(id==null)return List.of();
        return jdbc.query("SELECT d.id,d.code,d.name,d.active,"+ACTIVE_HEAD+" AS head_employee_id FROM departments d JOIN employees e ON e.department_id=d.id WHERE e.id=?",(rs,n)->department(rs),id);
    }

    @GetMapping("/leave-types")
    public List<Map<String,Object>> leaveTypes() {
        List<Map<String,Object>> result=new ArrayList<>();
        jdbc.query("SELECT code,name,coalesce(description,'') AS description,active FROM leave_types ORDER BY code",rs->{
            String code=rs.getString("code");Map<String,Object> row=new LinkedHashMap<>();row.put("code",code);row.put("name",rs.getString("name"));row.put("description",rs.getString("description"));
            row.put("annual_limit",code.equals("WL")?"5.000":null);row.put("cumulative",code.equals("VL")||code.equals("SL"));row.put("deduction_pool",code.equals("VL")?"VL":code.equals("SL")?"SL":"OTHER");
            row.put("eligibility_statuses",List.of("PERMANENT","TEMPORARY","COTERMINOUS","FIXED_TERM","CONTRACTUAL","CASUAL","SUBSTITUTE"));row.put("attachment_required",code.equals("SL"));row.put("confidential_remarks",code.equals("SL")||code.equals("WL"));
            row.put("max_consecutive_days",code.equals("WL")?"3.000":null);row.put("available_from_assumption",code.equals("WL"));row.put("rule_options",code.equals("WL")?Map.of("effective_from","2026-01-01","non_cumulative",true,"forfeit_at_year_end",true,"filing_notice_days",5,"jo_cos_subject_to_contract",true):Map.of());
            result.add(row);
        });
        return result;
    }

    @GetMapping("/applications")
    public List<Map<String,Object>> applicationList() {
        UUID user=userId();String predicate;Object[] params;
        if(role("HR")||role("SYSTEM_ADMIN")){predicate="TRUE";params=new Object[]{};}
        else if(role("EMPLOYEE")){UUID employee=employeeId(user);if(employee==null)return List.of();predicate="a.employee_id=?";params=new Object[]{employee};}
        else if(role("DEPARTMENT_HEAD")){predicate="EXISTS(SELECT 1 FROM leave_application_routes r WHERE r.application_id=a.id AND r.approver_id=? AND r.stage='DEPARTMENT_HEAD')";params=new Object[]{user};}
        else if(role("MAYOR")||role("VICE_MAYOR")){predicate="EXISTS(SELECT 1 FROM leave_application_routes r WHERE r.application_id=a.id AND r.approver_id=? AND r.stage='APPROVING_AUTHORITY')";params=new Object[]{user};}
        else return List.of();
        return jdbc.query("SELECT a.*,coalesce(a.employee_no_snapshot,e.employee_no) employee_no,coalesce(a.first_name_snapshot,e.first_name) first_name,coalesce(a.last_name_snapshot,e.last_name) last_name,lt.code leave_code,lt.name leave_name,c.remarks cancelled_remarks FROM leave_applications a JOIN employees e ON e.id=a.employee_id LEFT JOIN leave_types lt ON lt.id=a.leave_type_id LEFT JOIN leave_application_cancellations c ON c.application_id=a.id WHERE "+predicate+" ORDER BY a.created_at DESC,a.id DESC",(rs,n)->application(rs,user),params);
    }

    @GetMapping("/employees/{employeeId}/ledger")
    public List<Map<String,Object>> ledger(@PathVariable UUID employeeId) {
        authorizeLedger(employeeId);boolean canRemarks=employeeId.equals(employeeId(userId()))||role("HR")||role("SYSTEM_ADMIN");
        return ledgerRows(employeeId,canRemarks);
    }

    @GetMapping("/employees/{employeeId}/balance")
    public Map<String,String> balance(@PathVariable UUID employeeId) {
        authorizeLedger(employeeId);Map<String,String> result=new LinkedHashMap<>();
        for(String code:List.of("VL","SL","OTHER")) result.put(code.toLowerCase(),wire(jdbc.queryForObject("SELECT coalesce(sum(CASE WHEN t.transaction_type IN ('DEDUCTION','ADJUSTMENT_DEBIT') THEN -t.amount ELSE t.amount END),0) FROM leave_transactions t JOIN leave_accounts a ON a.id=t.leave_account_id JOIN leave_types lt ON lt.id=a.leave_type_id WHERE a.employee_id=? AND (lt.code=? OR (?='OTHER' AND lt.code NOT IN ('VL','SL')))",BigDecimal.class,employeeId,code,code)));
        return result;
    }

    @GetMapping("/employees/{employeeId}/ledger.csv")
    public ResponseEntity<byte[]> ledgerCsv(@PathVariable UUID employeeId) {
        authorizeLedger(employeeId);boolean canRemarks=employeeId.equals(employeeId(userId()))||role("HR")||role("SYSTEM_ADMIN");
        StringBuilder csv=new StringBuilder("effective_date,period_ym,event_type,vl_delta,sl_delta,other_delta,remarks\r\n");
        for(Map<String,Object> row:ledgerRows(employeeId,canRemarks)) csv.append(String.join(",",List.of(cell(row.get("effective_date")),cell(row.get("period_ym")),cell(row.get("event_type")),cell(row.get("vl_delta")),cell(row.get("sl_delta")),cell(row.get("other_delta")),cell(row.get("remarks"))))).append("\r\n");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv; charset=UTF-8")).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=leave-ledger.csv").body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/applications/{id}/print")
    public Map<String,Object> printable(@PathVariable UUID id) {
        UUID user=userId();Map<String,Object> row=jdbc.query("SELECT a.*,coalesce(a.first_name_snapshot,e.first_name) first_name,coalesce(a.last_name_snapshot,e.last_name) last_name,lt.code leave_code,lt.name leave_name,c.remarks cancelled_remarks FROM leave_applications a JOIN employees e ON e.id=a.employee_id LEFT JOIN leave_types lt ON lt.id=a.leave_type_id LEFT JOIN leave_application_cancellations c ON c.application_id=a.id WHERE a.id=?",rs->rs.next()?application(rs,user):null,id);
        if(row==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND,"Leave application not found.");
        if(!"APPROVED".equals(row.get("status"))||row.get("cancelled")!=null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Only an approved, non-cancelled application can be printed.");
        if(!role("HR")&&!role("SYSTEM_ADMIN")&&!java.util.Objects.equals(employeeId(user),row.get("employee_id")))throw new AccessDeniedException("Application is outside your scope.");
        return row;
    }

    private Map<String,Object> application(java.sql.ResultSet rs,UUID viewer) throws java.sql.SQLException {
        UUID id=rs.getObject("id",UUID.class),owner=rs.getObject("employee_id",UUID.class);String code=rs.getString("leave_code");boolean privateType="WL".equals(code)||"SL".equals(code);boolean own=owner.equals(employeeId(viewer));
        String status=rs.getString("status");if(rs.getString("cancelled_remarks")!=null)status="CANCELLED";else status=switch(status){case "PENDING_DEPARTMENT_HEAD"->"SUBMITTED";case "PENDING_APPROVING_AUTHORITY"->"RECOMMENDED";case "PENDING_HR_CERTIFICATION"->"HR_CERTIFIED";case "FINALIZED"->"APPROVED";default->status;};
        Map<String,Object> m=new LinkedHashMap<>();m.put("id",id);m.put("version",rs.getLong("version"));m.put("employee_id",owner);m.put("employee_name",String.join(" ",List.of(nullSafe(rs.getString("first_name")),nullSafe(rs.getString("last_name"))).stream().filter(s->!s.isBlank()).toList()));
        m.put("leave_type_code",code);m.put("leave_type_name",rs.getString("leave_name"));m.put("start_date",rs.getDate("start_date")==null?null:rs.getDate("start_date").toLocalDate());m.put("end_date",rs.getDate("end_date")==null?null:rs.getDate("end_date").toLocalDate());
        m.put("working_days",wire(rs.getBigDecimal("working_days")));m.put("purpose",privateType&&!own?"Confidential leave details":firstNonblank(rs.getString("location"),rs.getString("illness"),rs.getString("remarks")));
        m.put("confidential_remarks",privateType&&!own?null:rs.getString("illness"));m.put("status",status);m.put("document_number",null);m.put("certified_balance_snapshot",null);m.put("signatory_name_snapshot",null);m.put("signatory_title_snapshot",null);
        m.put("cancellation_remarks",rs.getString("cancelled_remarks"));m.put("created_at",rs.getTimestamp("created_at")==null?null:rs.getTimestamp("created_at").toInstant().toString());m.put("cancelled",rs.getString("cancelled_remarks"));return m;
    }
    private List<Map<String,Object>> ledgerRows(UUID employee,boolean remarks) {
        return jdbc.query("SELECT t.id,a.employee_id,t.effective_date,t.created_at,t.transaction_type,t.amount,t.reference,t.remarks,lt.code FROM leave_transactions t JOIN leave_accounts a ON a.id=t.leave_account_id JOIN leave_types lt ON lt.id=a.leave_type_id WHERE a.employee_id=? ORDER BY t.effective_date,t.created_at,t.id",(rs,n)->{
            BigDecimal amount=rs.getBigDecimal("amount");String type=rs.getString("transaction_type");boolean debit=type.equals("DEDUCTION")||type.equals("ADJUSTMENT_DEBIT");if(debit)amount=amount.negate();String code=rs.getString("code");
            Map<String,Object> m=new LinkedHashMap<>();m.put("id",rs.getObject("id"));m.put("employee_id",rs.getObject("employee_id"));m.put("effective_date",rs.getDate("effective_date").toLocalDate());m.put("period_ym",rs.getDate("effective_date").toLocalDate().toString().substring(0,7));m.put("event_type",type);m.put("vl_delta",wire(code.equals("VL")?amount:BigDecimal.ZERO));m.put("sl_delta",wire(code.equals("SL")?amount:BigDecimal.ZERO));m.put("other_delta",wire(!code.equals("VL")&&!code.equals("SL")?amount:BigDecimal.ZERO));m.put("source_ref_id",rs.getString("reference"));m.put("remarks",remarks&&!code.equals("WL")?rs.getString("remarks"):null);m.put("created_at",rs.getTimestamp("created_at").toInstant().toString());return m;
        },employee);
    }
    private void authorizeLedger(UUID employee) { UUID self=employeeId(userId());if(employee.equals(self)||role("HR")||role("SYSTEM_ADMIN"))return;
        if(role("DEPARTMENT_HEAD")&&jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM employees e JOIN signing_authorities s ON s.department_id=e.department_id WHERE e.id=? AND s.user_id=? AND s.authority_type='DEPARTMENT_HEAD' AND s.active AND s.effective_from<=current_date AND (s.effective_to IS NULL OR s.effective_to>=current_date))",Boolean.class,employee,userId()))return;
        throw new AccessDeniedException("Employee ledger is outside your authorized scope."); }
    private UUID userId(){Authentication a=SecurityContextHolder.getContext().getAuthentication();if(a==null||!(a.getPrincipal() instanceof AccountPrincipal p))throw new AccessDeniedException("Sign in again.");return p.getUserId();}
    private UUID employeeId(UUID user){return accounts.findById(user).map(a->a.getEmployee()==null?null:a.getEmployee().getId()).orElse(null);}
    private boolean role(String name){return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_"+name));}
    private static Map<String,Object> employee(java.sql.ResultSet rs)throws java.sql.SQLException{Map<String,Object> m=new LinkedHashMap<>();UUID id=rs.getObject("id",UUID.class);m.put("id",id);m.put("employee_no",rs.getString("employee_no"));m.put("full_name",String.join(" ",List.of(nullSafe(rs.getString("first_name")),nullSafe(rs.getString("middle_name")),nullSafe(rs.getString("last_name")),nullSafe(rs.getString("suffix"))).stream().filter(s->!s.isBlank()).toList()));m.put("department_id",rs.getObject("department_id"));m.put("position_title",rs.getString("position_title"));m.put("salary_grade",null);m.put("employment_status",rs.getString("employment_status"));m.put("date_hired",rs.getDate("date_hired")==null?null:rs.getDate("date_hired").toLocalDate());m.put("separation_date",rs.getDate("separation_date")==null?null:rs.getDate("separation_date").toLocalDate());m.put("biometric_user_id",null);m.put("is_active",rs.getBoolean("active"));m.put("explicit_leave_rule",null);return m;}
    private static Map<String,Object> department(java.sql.ResultSet rs)throws java.sql.SQLException{Map<String,Object>m=new LinkedHashMap<>();m.put("id",rs.getObject("id"));m.put("code",rs.getString("code"));m.put("name",rs.getString("name"));m.put("head_employee_id",rs.getObject("head_employee_id"));m.put("is_active",rs.getBoolean("active"));return m;}
    private static String cell(Object value){String text=value==null?"":value.toString();if(FORMULA.matcher(text).matches())text="'"+text;return "\""+text.replace("\"","\"\"")+"\"";}
    private static String wire(BigDecimal value){return (value==null?BigDecimal.ZERO:value).setScale(3,java.math.RoundingMode.HALF_UP).toPlainString();}
    private static String nullSafe(String value){return value==null?"":value;}
    private static String firstNonblank(String... values){for(String value:values)if(value!=null&&!value.isBlank())return value;return "";}
}
