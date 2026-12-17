package gov.lgu.hrmis.api;

import gov.lgu.hrmis.employee.dto.EmployeeForm;
import gov.lgu.hrmis.employee.dto.EmployeeView;
import gov.lgu.hrmis.employee.service.EmployeeService;
import gov.lgu.hrmis.identity.authority.AuthorityForm;
import gov.lgu.hrmis.identity.authority.SigningAuthorityService;
import gov.lgu.hrmis.identity.entity.AuthorityType;
import gov.lgu.hrmis.identity.repository.UserAccountRepository;
import gov.lgu.hrmis.organization.department.DepartmentForm;
import gov.lgu.hrmis.organization.department.DepartmentService;
import gov.lgu.hrmis.organization.department.DepartmentView;
import gov.lgu.hrmis.organization.position.PositionRepository;
import java.util.List;
import java.util.UUID;
import java.time.Clock;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class MasterDataApiController {
    private final EmployeeService employees;
    private final DepartmentService departments;
    private final PositionRepository positions;
    private final SigningAuthorityService authorities;
    private final UserAccountRepository accounts;
    private final Clock clock;
    public MasterDataApiController(EmployeeService employees,DepartmentService departments,PositionRepository positions,
            SigningAuthorityService authorities,UserAccountRepository accounts,Clock clock){this.employees=employees;this.departments=departments;this.positions=positions;this.authorities=authorities;this.accounts=accounts;this.clock=clock;}

    @PostMapping("/employees")
    @PreAuthorize("hasAnyRole('HR','SYSTEM_ADMIN')")
    public EmployeeWire createEmployee(@RequestBody EmployeeBody value) {
        EmployeeForm form=new EmployeeForm();form.setEmployeeNo(value.employee_no());form.setDepartmentId(value.department_id());
        form.setPositionId(positions.findAllByActiveTrueOrderByTitleAsc().stream().filter(p->p.getTitle().equals(value.position_title())).map(p->p.getId()).findFirst().orElseThrow(()->new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,"Choose an existing active position title.")));
        String[] names=(value.full_name()==null?"":value.full_name().strip()).split("\\s+",2);form.setFirstName(names.length==0?"":names[0]);form.setLastName(names.length<2?"":names[1]);form.setEmploymentStatus(value.employment_status());form.setDateHired(value.date_hired());form.setActive(true);
        return wire(employees.create(form));
    }

    @PostMapping("/departments")
    @Transactional
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public DepartmentWire createDepartment(@RequestBody DepartmentBody value){
        DepartmentForm form=new DepartmentForm();form.setCode(value.code());form.setName(value.name());
        DepartmentView created=departments.create(form);
        if(value.head_employee_id()!=null){
            var account=accounts.findByEmployee_Id(value.head_employee_id()).orElseThrow(()->new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,"The selected department head must have an account."));
            AuthorityForm assignment=new AuthorityForm();assignment.setAuthorityType(AuthorityType.DEPARTMENT_HEAD);assignment.setUserId(account.getId());assignment.setDepartmentId(created.id());assignment.setEffectiveFrom(java.time.LocalDate.now(clock));assignment.setActive(true);
            authorities.save(null,assignment);
        }
        return new DepartmentWire(created.id(),created.code(),created.name(),value.head_employee_id(),created.active());
    }

    private static EmployeeWire wire(EmployeeView e){return new EmployeeWire(e.id(),e.employeeNo(),e.lastName()+", "+e.firstName(),e.departmentId(),e.positionTitle(),e.employmentStatus(),e.dateHired(),null,null,e.active(),null);}
    private static DepartmentWire wire(DepartmentView d){return new DepartmentWire(d.id(),d.code(),d.name(),null,d.active());}
    public record EmployeeBody(String employee_no,String full_name,UUID department_id,String position_title,String employment_status,java.time.LocalDate date_hired,Integer salary_grade,String explicit_leave_rule){}
    public record DepartmentBody(String code,String name,UUID head_employee_id){}
    public record EmployeeWire(UUID id,String employee_no,String full_name,UUID department_id,String position_title,String employment_status,java.time.LocalDate date_hired,java.time.LocalDate separation_date,String biometric_user_id,boolean is_active,String explicit_leave_rule){}
    public record DepartmentWire(UUID id,String code,String name,UUID head_employee_id,boolean is_active){}
}
