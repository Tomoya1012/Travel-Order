package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.authority.*;
import gov.lgu.hrmis.leave.application.*;
import gov.lgu.hrmis.leave.account.*;
import gov.lgu.hrmis.leave.type.LeaveTypeRepository;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest @ActiveProfiles("test") @Import(SignedWorkflowIntegrationSupport.TestTime.class)
abstract class SignedWorkflowIntegrationSupport extends WorkIntegrationSupport {
    static final LocalDate DAY=LocalDate.of(2026,7,6);
    static final String PASSWORD="Fictional test password 2026!";
    static final class TestClock extends Clock {
        Instant now=Instant.parse("2026-08-31T16:30:00Z");
        public ZoneId getZone(){return ZoneId.of("Asia/Manila");}
        public Clock withZone(ZoneId zone){return Clock.fixed(now,zone);}
        public Instant instant(){return now;}
    }
    @TestConfiguration static class TestTime {
        @Bean @Primary TestClock testClock(){return new TestClock();}
    }
    @Autowired TestClock clock;
    @Autowired LeaveApplicationService applications;
    @Autowired ApplicationSigningService applicantSigning;
    @Autowired DepartmentHeadSigningService headSigning;
    @Autowired ApprovingAuthoritySigningService authoritySigning;
    @Autowired HrCertificationSigningService hrSigning;
    @Autowired HrCertificationService certification;
    @Autowired SigningAuthorityService authorities;
    @Autowired LeaveCreditService credits;
    @Autowired LeaveTypeRepository types;
    @Autowired IntakeReadinessService readiness;
    @Autowired PlatformTransactionManager transactions;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper fixtureJson;
    @Autowired gov.lgu.hrmis.leave.calculation.LeaveCalculationService fixtureCalculator;
    LegacyPaidWorkflowFixture legacy(){return new LegacyPaidWorkflowFixture(this,fixtureJson,fixtureCalculator);}
    UserAccount applicant,head,mayor,certifier;
    @BeforeEach void signedWorkflowFixtures(){
        clock.now=Instant.parse("2026-08-31T16:30:00Z");
        employee.revise(employee.getEmployeeNo(),employee.getDepartment(),employee.getPosition(),"Example","Fictional",null,null,new BigDecimal("30000"),null,null,true);
        employees.saveAndFlush(employee);
        applicant=new UserAccount(employee,unique(),null,encoder.encode(PASSWORD));applicant.enable();users.saveAndFlush(applicant);
        userRoles.saveAndFlush(new UserRole(applicant,roles.findByCode(RoleCode.EMPLOYEE).orElseThrow(),null));
        head=account(RoleCode.DEPARTMENT_HEAD);mayor=account(RoleCode.MAYOR);certifier=account(RoleCode.HR);
        authority(AuthorityType.DEPARTMENT_HEAD,head);authority(AuthorityType.MAYOR,mayor);authority(AuthorityType.HR_CERTIFIER,certifier);
        assign(standard(),START,null);
        var opening=new OpeningBalanceForm();opening.setEmployeeId(employee.getId());opening.setLeaveTypeId(types.findByCode("VL").orElseThrow().getId());
        opening.setAmount(new BigDecimal("15.250"));opening.setEffectiveDate(DAY.minusDays(6));opening.setVerified(true);opening.setSource("FICTIONAL");opening.setReference(unique());
        as(hr,()->credits.initialize(opening));
        as(hr,()->readiness.verify(employee.getId(),DAY.withDayOfMonth(1),DAY.withDayOfMonth(31),"Fictional verified coverage",true));
    }
    void authority(AuthorityType type,UserAccount user){
        var f=new AuthorityForm();f.setAuthorityType(type);f.setUserId(user.getId());f.setDepartmentId(employee.getDepartment().getId());f.setEffectiveFrom(START);
        as(admin,()->authorities.save(null,f));
    }
    UUID submitted(){
        var f=new ApplicationForm();f.setLeaveTypeId(types.findByCode("VL").orElseThrow().getId());f.setStartDate(DAY);f.setEndDate(DAY);
        f.setCommutation(Commutation.NOT_REQUESTED);f.setDetailKind(DetailKind.WITHIN_PHILIPPINES);f.setLocation("Fictional destination");
        UUID id=as(applicant,()->applications.save(null,f));resubmit(id);return id;
    }
    void resubmit(UUID id){as(applicant,()->applicantSigning.submit(id,applicantSigning.prepare(id,applications.get(id).getVersion()),PASSWORD,png(),"image/png"));}
    void recommend(UUID id,HeadDecision decision){
        var f=new HeadActionForm();f.setVersion(as(applicant,()->applications.get(id).getVersion()));f.setDecision(decision);f.setRemarks("Fictional recommendation");
        as(head,()->headSigning.commit(id,headSigning.prepare(id,f),PASSWORD,png(),"image/png"));
    }
    UUID routed(){UUID id=submitted();recommend(id,HeadDecision.FOR_APPROVAL);return id;}
    void decide(UUID id,AuthorityDecision decision){
        var f=new AuthorityDecisionForm();f.setVersion(as(applicant,()->applications.get(id).getVersion()));f.setDecision(decision);f.setRemarks("Fictional decision");
        as(mayor,()->authoritySigning.commit(id,authoritySigning.prepare(id,f),PASSWORD,png(),"image/png"));
    }
    UUID approved(){UUID id=routed();decide(id,AuthorityDecision.APPROVE);return id;}
    void finish(UUID id){as(certifier,()->hrSigning.commit(id,hrSigning.prepare(id,certification.get(id).getVersion()),PASSWORD,png(),"image/png"));}
    long count(String table,UUID id){return jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE application_id=?",Long.class,id);}
    String state(UUID id){return jdbc.queryForObject("SELECT status FROM leave_applications WHERE id=?",String.class,id);}
    List<String> rows(String table){return jdbc.queryForList("SELECT to_jsonb(t)::text FROM "+table+" t ORDER BY to_jsonb(t)::text",String.class);}
    byte[] png(){
        try{var image=new BufferedImage(600,200,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
            g.setColor(Color.WHITE);g.fillRect(0,0,600,200);g.setColor(Color.BLACK);g.drawLine(40,40,250,120);g.drawLine(250,120,430,55);g.dispose();
            var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
}
