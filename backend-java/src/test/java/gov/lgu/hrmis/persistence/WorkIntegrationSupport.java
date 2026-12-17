package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.employee.entity.Employee;
import gov.lgu.hrmis.employee.repository.EmployeeRepository;
import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.organization.department.*;
import gov.lgu.hrmis.organization.position.*;
import gov.lgu.hrmis.security.AccountPrincipal;
import gov.lgu.hrmis.work.schedule.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

abstract class WorkIntegrationSupport extends PostgresIntegrationTestSupport {
    static final LocalDate START=LocalDate.of(2026,6,1);
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository users;
    @Autowired UserRoleRepository userRoles;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder encoder;
    @Autowired EmployeeRepository employees;
    @Autowired DepartmentRepository departments;
    @Autowired PositionRepository positions;
    @Autowired WorkScheduleService schedules;
    @Autowired ScheduleAssignmentService assignments;
    UserAccount admin,hr;
    Employee employee;
    @Autowired gov.lgu.hrmis.identity.authority.SigningAuthorityService intakeAuthorities;
    // Older stage-specific regressions may deliberately remove downstream configuration
    // after submission. Intake itself now requires a complete valid route.
    List<UUID> completeIntakeRoute() {
        var added=new ArrayList<UUID>();
        for(var type:List.of(AuthorityType.MAYOR,AuthorityType.HR_CERTIFIER)) {
            String codes=type==AuthorityType.MAYOR?"'MAYOR','VICE_MAYOR'":"'HR_CERTIFIER'";
            if(jdbc.queryForObject("SELECT count(*) FROM signing_authorities WHERE active AND authority_type IN ("+codes+") AND (department_id=? OR department_id IS NULL)",Integer.class,employee.getDepartment().getId())==0){
                var user=account(type==AuthorityType.HR_CERTIFIER?RoleCode.HR:RoleCode.MAYOR);
                var form=new gov.lgu.hrmis.identity.authority.AuthorityForm();form.setAuthorityType(type);form.setUserId(user.getId());form.setDepartmentId(employee.getDepartment().getId());form.setEffectiveFrom(START);
                added.add(as(admin,()->intakeAuthorities.save(null,form)));
            }
        }
        return added;
    }
    void withCompleteIntakeRoute(Runnable submit) {
        var added=completeIntakeRoute();
        try {submit.run();} finally {for(UUID id:added)jdbc.update("UPDATE signing_authorities SET active=false WHERE id=?",id);}
    }
    @BeforeEach void fixtures() {
        admin=account(RoleCode.SYSTEM_ADMIN);hr=account(RoleCode.HR);
        var department=departments.saveAndFlush(new Department(unique(),"Fictional department"));
        var position=positions.saveAndFlush(new Position("Fictional position"));
        employee=employees.saveAndFlush(new Employee(unique(),department,position,"Example","Fictional",null,null,null,null,null));
    }
    @AfterEach void clearSecurity() { SecurityContextHolder.clearContext(); }
    UserAccount account(RoleCode role) {
        var a=new UserAccount(null,unique(),null,encoder.encode("Fictional test password 2026!"));a.enable();users.saveAndFlush(a);
        userRoles.saveAndFlush(new UserRole(a,roles.findByCode(role).orElseThrow(),null));return a;
    }
    AccountPrincipal principal(UserAccount a) {
        var codes=jdbc.queryForList("SELECT r.code FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=?",String.class,a.getId());
        return new AccountPrincipal(a.getId(),a.getUsername(),codes.stream().map(r->new SimpleGrantedAuthority("ROLE_"+r)).toList(),a.getCredentialsVersion(),a.isPasswordChangeRequired());
    }
    <T> T as(UserAccount a,Supplier<T> action) {
        var previous=SecurityContextHolder.getContext();var context=SecurityContextHolder.createEmptyContext();var p=principal(a);
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(p,null,p.getAuthorities()));SecurityContextHolder.setContext(context);
        try{return action.get();}finally{SecurityContextHolder.setContext(previous);}
    }
    ScheduleForm standard() {
        var f=new ScheduleForm();f.setCode(unique());f.setName("Fictional standard");f.setKind(ScheduleKind.STANDARD_OR_FLEXIBLE);f.setApprovalReference("Fictional approved schedule");
        for(var day:f.getDays()) day.setWorkingMinutes(day.getDayOfWeek()<=5?480:0);
        return f;
    }
    ScheduleForm compressed() {
        var f=standard();f.setKind(ScheduleKind.COMPRESSED_FOUR_DAY);f.setName("Fictional compressed");
        for(var day:f.getDays()) day.setWorkingMinutes(day.getDayOfWeek()<=4?600:0);
        return f;
    }
    ScheduleAssignmentForm assignment(UUID scheduleId,LocalDate from,LocalDate through) {
        var f=new ScheduleAssignmentForm();f.setEmployeeId(employee.getId());f.setScheduleId(scheduleId);f.setEffectiveFrom(from);f.setEffectiveTo(through);return f;
    }
    UUID assign(ScheduleForm form,LocalDate from,LocalDate through) {
        return as(admin,()->{var id=schedules.save(null,form);assignments.save(null,assignment(id,from,through));return id;});
    }
    List<UUID> parallel(Supplier<UUID> first,Supplier<UUID> second) throws Exception {
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{gate.await();return first.get();});var b=pool.submit(()->{gate.await();return second.get();});gate.countDown();
            return Arrays.asList(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
        }
    }
    long events(UUID id,String type) { return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE entity_id=? AND entity_type=?",Long.class,id,type); }
    static String unique() { return "test-"+UUID.randomUUID().toString().replace("-",""); }
}
