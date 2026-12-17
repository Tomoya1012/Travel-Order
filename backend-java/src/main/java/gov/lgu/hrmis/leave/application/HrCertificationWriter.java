package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.account.*;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.security.*;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service @PreAuthorize("hasRole('HR')") @Transactional(isolation=Isolation.SERIALIZABLE)
class HrCertificationWriter {
    private final FoundationActor actor;
    private final LeaveApplicationRepository applications;
    private final HrCertificationService views;
    private final SigningAuthorityRepository authorities;
    private final UserAccountRepository users;
    private final LeaveAccountRepository accounts;
    private final LeaveCreditService credits;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final Clock clock;
    HrCertificationWriter(FoundationActor actor,LeaveApplicationRepository applications,HrCertificationService views,
            SigningAuthorityRepository authorities,UserAccountRepository users,LeaveAccountRepository accounts,
            LeaveCreditService credits,JdbcTemplate jdbc,AuditService audit,Clock clock) {
        this.actor=actor;this.applications=applications;this.views=views;this.authorities=authorities;this.users=users;
        this.accounts=accounts;this.credits=credits;this.jdbc=jdbc;this.audit=audit;this.clock=clock;
    }
    public UUID prepare(UUID id,long version) {
        UUID user=actor.require(RoleCode.HR);views.get(id);
        var a=applications.lockById(id).orElseThrow(HrCertificationService::missing);pending(a,version);
        var review=views.calculate(a);ready(review);
        String snapshot=views.snapshot(review);UUID token=UUID.randomUUID();var now=clock.instant();
        jdbc.update("""
            INSERT INTO leave_hr_challenges(id,application_id,revision,application_version,actor_id,credentials_version,
             calculation,calculation_hash,created_at,expires_at) VALUES(?,?,?,?,?,?,?::jsonb,?,?,?)
            """,token,id,a.revision,a.version,user,users.findById(user).orElseThrow().getCredentialsVersion(),snapshot,hash(snapshot),Timestamp.from(now),Timestamp.from(now.plusSeconds(600)));
        return token;
    }
    public Map<String,Object> challenge(UUID id,UUID token) {
        UUID user=actor.require(RoleCode.HR);views.get(id);return intent(id,token,user);
    }
    private Map<String,Object> intent(UUID id,UUID token,UUID user) {
        var rows=jdbc.queryForList("SELECT * FROM leave_hr_challenges WHERE id=? AND application_id=? AND actor_id=?",token,id,user);
        if(rows.size()!=1)throw new FoundationValidationException("Start a fresh HR signing session.");return rows.getFirst();
    }
    public UUID commit(UUID id,UUID token,AccountPrincipal confirmed,SignatureImage.Validated image) {
        UUID user=actor.require(RoleCode.HR);
        var a=applications.lockById(id).orElseThrow(HrCertificationService::missing);
        var route=views.route(a,user);var c=intent(id,token,user);
        pending(a,((Number)c.get("application_version")).longValue());
        if(!user.equals(confirmed.getUserId())||users.findById(user).orElseThrow().getCredentialsVersion()!=confirmed.getCredentialsVersion()
            ||((Number)c.get("credentials_version")).longValue()!=confirmed.getCredentialsVersion())throw new AccessDeniedException("Your account changed. Sign in again.");
        authorities.lockById((UUID)route.get("authority_assignment_id")).orElseThrow(HrCertificationService::missing);
        jdbc.queryForObject("SELECT revision FROM signing_authority_guard WHERE id=1 FOR SHARE",Long.class);
        views.eligible(route);
        var now=clock.instant();
        if(((Number)c.get("revision")).intValue()!=a.revision||!((Timestamp)c.get("expires_at")).toInstant().isAfter(now))
            throw new MasterDataConflictException("HR signing session expired. Review and sign again.");
        var account=accounts.findByEmployeeIdAndLeaveTypeId(a.employeeId,a.leaveTypeId)
            .orElseThrow(()->new FoundationValidationException("Verified leave account not found."));
        accounts.lockForPosting(account.getId()).orElseThrow();
        var review=views.calculate(a);ready(review);String snapshot=views.snapshot(review);
        if(!hash(snapshot).equals(c.get("calculation_hash")))throw new MasterDataConflictException("Calculation, readiness or balance changed. Review and sign again.");
        var charge=review.allocation()==null?review.deduction().calculation().chargeableUnits():review.allocation().deduction();
        var posting=charge.signum()>0?credits.finalizeDeduction(id,account.getId(),a.employeeId,a.leaveTypeId,charge):
            new LeaveCreditService.DeductionPosting(null,review.deduction().balance().currentBalance(),review.deduction().balance().currentBalance(),java.time.LocalDate.now(clock));
        UUID evidence=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO leave_hr_certifications(id,application_id,revision,challenge_id,route_id,actor_id,transaction_id,
             calculation,certified_charge,balance_before,balance_after,effective_date,signed_at,png,sha256,width,height,days_with_pay,days_without_pay)
            VALUES(?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,?,?,?,?,?,?)
            """,evidence,id,a.revision,token,route.get("id"),user,posting.transactionId(),snapshot,charge,posting.before(),posting.after(),posting.effectiveDate(),Timestamp.from(now),image.png(),image.hash(),SignatureImage.WIDTH,SignatureImage.HEIGHT,
            review.allocation()==null?null:review.allocation().daysWithPay(),review.allocation()==null?null:review.allocation().daysWithoutPay());
        jdbc.update("""
            INSERT INTO leave_application_events(application_id,revision,actor_id,occurred_at,action,stage,route_id,hr_certification_id)
            VALUES(?,?,?,?,'HR_CERTIFIED_FINALIZED','HR_CERTIFICATION',?,?)
            """,id,a.revision,user,Timestamp.from(now),route.get("id"),evidence);
        a.status=ApplicationStatus.FINALIZED;applications.saveAndFlush(a);
        audit.record(user,"LEAVE_APPLICATION",id,"HR_CERTIFIED_FINALIZED",null,
            Map.of("certificationId",evidence,"posting",posting.transactionId()==null?"NO_DEDUCTION_UNPAID":posting.transactionId().toString(),"charge",charge,"revision",a.revision,"sha256",image.hash()));
        return id;
    }
    private void pending(LeaveApplication a,long version) {
        if(a.status!=ApplicationStatus.PENDING_HR_CERTIFICATION||a.version!=version)throw new MasterDataConflictException("Application changed or is already finalized. Reload before acting.");
    }
    private void ready(HrCertificationService.FinalReview review) {if(!review.ready())throw new FoundationValidationException(String.join(" ",review.blockers()));}
    private String hash(String value){return SignatureImage.hash(value.getBytes(StandardCharsets.UTF_8));}
}
