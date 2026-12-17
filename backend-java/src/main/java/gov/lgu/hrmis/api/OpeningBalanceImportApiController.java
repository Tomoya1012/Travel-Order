package gov.lgu.hrmis.api;

import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.account.LeaveAccountRepository;
import gov.lgu.hrmis.leave.account.LeaveCreditService;
import gov.lgu.hrmis.leave.account.OpeningBalanceForm;
import gov.lgu.hrmis.leave.transaction.AdjustmentForm;
import gov.lgu.hrmis.leave.transaction.TransactionType;
import gov.lgu.hrmis.leave.type.LeaveTypeRepository;
import gov.lgu.hrmis.security.FoundationActor;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/employees/opening-balances")
@PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
public class OpeningBalanceImportApiController {
    private final EmployeeRepository employees;
    private final LeaveTypeRepository types;
    private final LeaveAccountRepository accounts;
    private final LeaveCreditService credits;
    private final FoundationActor actor;

    public OpeningBalanceImportApiController(EmployeeRepository employees,LeaveTypeRepository types,LeaveAccountRepository accounts,
            LeaveCreditService credits,FoundationActor actor){this.employees=employees;this.types=types;this.accounts=accounts;this.credits=credits;this.actor=actor;}

    @PostMapping("/import")
    @Transactional
    public ImportResult upload(MultipartFile file) {
        actor.require(RoleCode.HR);
        if(file==null||file.isEmpty()||file.getSize()>2_000_000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Upload a CSV smaller than 2 MB.");
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(file.getInputStream(),StandardCharsets.UTF_8))){
            String header=reader.readLine();if(header==null||!parse(header).equals(List.of("employee_no","cut_off_date","vl","sl","event_type","remarks")))throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"CSV header must be employee_no,cut_off_date,vl,sl,event_type,remarks.");
            List<Row> rows=new ArrayList<>();String line;int number=1;
            while((line=reader.readLine())!=null){number++;if(line.isBlank())continue;List<String> cols=parse(line);if(cols.size()!=6)throw invalid(number,"Expected six columns.");
                try{rows.add(new Row(cols.get(0).strip(),LocalDate.parse(cols.get(1).strip()),new BigDecimal(cols.get(2).strip()),new BigDecimal(cols.get(3).strip()),cols.get(4).strip(),cols.get(5).strip(),number));}
                catch(RuntimeException bad){throw invalid(number,"Invalid date or decimal value.");}}
            if(rows.isEmpty())throw invalid(2,"CSV has no data rows.");
            Map<String,List<Row>> groups=new HashMap<>();for(Row row:rows)groups.computeIfAbsent(row.employeeNo()+"|"+row.cutoff(),key->new ArrayList<>()).add(row);
            for(List<Row> group:groups.values())if(group.size()>1){if(!group.getFirst().eventType().equals("OPENING_BALANCE"))throw invalid(group.getFirst().line(),"A duplicate employee/cut-off group must start with one OPENING_BALANCE row.");for(int i=1;i<group.size();i++)if(!group.get(i).eventType().equals("OPENING_ADJUSTMENT")||group.get(i).remarks().isBlank())throw invalid(group.get(i).line(),"Duplicate employee/cut-off rows require OPENING_ADJUSTMENT and remarks.");}
            Set<String> openingsInFile=new HashSet<>();groups.values().stream().filter(g->g.getFirst().eventType().equals("OPENING_BALANCE")).forEach(g->openingsInFile.add(g.getFirst().employeeNo()+"|"+g.getFirst().cutoff()));
            List<Prepared> prepared=new ArrayList<>();
            for(Row row:rows){var employee=employees.findByEmployeeNo(row.employeeNo()).filter(e->e.isActive()).orElseThrow(()->invalid(row.line(),"Active employee number not found."));
                if(row.vl().scale()>3||row.sl().scale()>3||row.vl().abs().compareTo(new BigDecimal("999999999.999"))>0||row.sl().abs().compareTo(new BigDecimal("999999999.999"))>0)throw invalid(row.line(),"Leave balance values must have at most three decimals.");
                if(!row.eventType().equals("OPENING_BALANCE")&&!row.eventType().equals("OPENING_ADJUSTMENT"))throw invalid(row.line(),"event_type must be OPENING_BALANCE or OPENING_ADJUSTMENT.");
                if(row.eventType().equals("OPENING_ADJUSTMENT")&&row.remarks().isBlank())throw invalid(row.line(),"OPENING_ADJUSTMENT requires remarks.");
                if(row.eventType().equals("OPENING_BALANCE")&&(row.vl().signum()<0||row.sl().signum()<0))throw invalid(row.line(),"Opening balances cannot be negative.");
                UUID vl=types.findByCode("VL").orElseThrow().getId(),sl=types.findByCode("SL").orElseThrow().getId();
                var va=accounts.findByEmployeeIdAndLeaveTypeId(employee.getId(),vl);var sa=accounts.findByEmployeeIdAndLeaveTypeId(employee.getId(),sl);
                if(row.eventType().equals("OPENING_BALANCE")&&(va.isPresent()||sa.isPresent()))throw invalid(row.line(),"Duplicate employee/cut-off opening requires OPENING_ADJUSTMENT with remarks.");
                boolean priorOpeningInFile=openingsInFile.contains(row.employeeNo()+"|"+row.cutoff())&&groups.get(row.employeeNo()+"|"+row.cutoff()).getFirst().line()<row.line();
                if(row.eventType().equals("OPENING_ADJUSTMENT")&&(va.isEmpty()||sa.isEmpty())&&!priorOpeningInFile)throw invalid(row.line(),"OPENING_ADJUSTMENT requires existing VL and SL opening accounts.");
                prepared.add(new Prepared(row,employee.getId(),vl,sl,va.map(a->a.getId()).orElse(null),sa.map(a->a.getId()).orElse(null)));
            }
            for(Prepared p:prepared){Row r=p.row();if(r.eventType().equals("OPENING_BALANCE")){initialize(p.employee(),p.vlType(),r.vl(),r.cutoff(),"VL:"+r.employeeNo()+":"+r.cutoff(),r.remarks());initialize(p.employee(),p.slType(),r.sl(),r.cutoff(),"SL:"+r.employeeNo()+":"+r.cutoff(),r.remarks());}
                else {UUID vl=p.vlAccount()==null?accounts.findByEmployeeIdAndLeaveTypeId(p.employee(),p.vlType()).orElseThrow().getId():p.vlAccount();UUID sl=p.slAccount()==null?accounts.findByEmployeeIdAndLeaveTypeId(p.employee(),p.slType()).orElseThrow().getId():p.slAccount();adjust(vl,r.vl(),r,"VL");adjust(sl,r.sl(),r,"SL");}}
            return new ImportResult(prepared.size());
        }catch(ResponseStatusException e){throw e;}catch(Exception e){throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"Opening balance import failed; no rows were committed.");}
    }
    private void initialize(UUID employee,UUID type,BigDecimal amount,LocalDate cutoff,String ref,String remarks){OpeningBalanceForm f=new OpeningBalanceForm();f.setEmployeeId(employee);f.setLeaveTypeId(type);f.setAmount(amount.abs());f.setEffectiveDate(cutoff);f.setSource("VERIFIED_IMPORT");f.setReference(ref);f.setRemarks(remarks);f.setVerified(true);credits.initialize(f);}
    private void adjust(UUID account,BigDecimal delta,Row row,String code){if(delta.signum()==0)return;AdjustmentForm f=new AdjustmentForm();f.setType(delta.signum()>0?TransactionType.ADJUSTMENT_CREDIT:TransactionType.ADJUSTMENT_DEBIT);f.setAmount(delta.abs());f.setEffectiveDate(row.cutoff());f.setReference("OPENING_ADJUSTMENT:"+row.employeeNo()+":"+row.cutoff()+":"+row.line()+":"+code);f.setRemarks(row.remarks());credits.adjust(account,f);}
    private static ResponseStatusException invalid(int line,String message){return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"CSV row "+line+": "+message);}
    private static List<String> parse(String line){List<String> out=new ArrayList<>();StringBuilder value=new StringBuilder();boolean quoted=false;for(int i=0;i<line.length();i++){char c=line.charAt(i);if(c=='"'&&quoted&&i+1<line.length()&&line.charAt(i+1)=='"'){value.append('"');i++;}else if(c=='"')quoted=!quoted;else if(c==','&&!quoted){out.add(value.toString());value.setLength(0);}else value.append(c);}if(quoted)throw new IllegalArgumentException("Unclosed CSV quote.");out.add(value.toString());return out;}
    private record Row(String employeeNo,LocalDate cutoff,BigDecimal vl,BigDecimal sl,String eventType,String remarks,int line){}
    private record Prepared(Row row,UUID employee,UUID vlType,UUID slType,UUID vlAccount,UUID slAccount){}
    public record ImportResult(int imported){}
}
