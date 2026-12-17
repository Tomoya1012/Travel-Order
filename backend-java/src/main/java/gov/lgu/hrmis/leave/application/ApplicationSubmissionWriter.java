package gov.lgu.hrmis.leave.application;
import gov.lgu.hrmis.audit.*; import gov.lgu.hrmis.security.*; import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.identity.repository.*; import gov.lgu.hrmis.identity.authority.*;
import gov.lgu.hrmis.leave.*; import gov.lgu.hrmis.organization.*;
import java.util.*; import java.time.*; import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service; import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize; import org.springframework.transaction.annotation.*;
/** Internal writer: only the password-confirming facade exposes submission to controllers. */
@Service @PreAuthorize("hasRole('EMPLOYEE')") @Transactional(isolation=Isolation.REPEATABLE_READ)
class ApplicationSubmissionWriter {
 @org.springframework.beans.factory.annotation.Autowired private SupportingDocumentEvidence supporting;
 @org.springframework.beans.factory.annotation.Autowired private SubmissionRouting routing;
 @org.springframework.beans.factory.annotation.Autowired private LeaveIntakeAvailability availability;
 private final LeaveOwner owner; private final FoundationActor actor; private final LeaveApplicationRepository applications;
 private final LeaveApplicationService service; private final SigningAuthorityService authorities; private final SigningAuthorityRepository authorityRows;
 private final JdbcTemplate jdbc; private final AuditService audit; private final ObjectMapper json; private final Clock clock;
 ApplicationSubmissionWriter(LeaveOwner owner,FoundationActor actor,LeaveApplicationRepository applications,LeaveApplicationService service,
 SigningAuthorityService authorities,SigningAuthorityRepository authorityRows,JdbcTemplate jdbc,AuditService audit,ObjectMapper json,Clock clock) {
 this.owner=owner;this.actor=actor;this.applications=applications;this.service=service;this.authorities=authorities;this.authorityRows=authorityRows;this.jdbc=jdbc;this.audit=audit;this.json=json;this.clock=clock;
 }
  public UUID prepare(UUID id,long version){return prepareReview(id,version).challenge();}
  public ApplicationSigningService.Review prepareReview(UUID id,long version){
  var u=owner.lock();var a=owned(id,u);LeaveApplicationService.editable(a,version,true);var preview=service.calculate(a);
  requireReady(preview);availability.requireRouting();UUID token=UUID.randomUUID();var now=clock.instant();
   var facts=reviewFacts(a,u,preview);
   jdbc.update("INSERT INTO leave_signing_challenges(id,application_id,actor_id,application_version,credentials_version,intent_hash,created_at,expires_at,review_snapshot) VALUES(?,?,?,?,?,?,?,?,?::jsonb)",
    token,id,u.getId(),a.version,u.getCredentialsVersion(),SubmissionReviewSnapshot.digest(facts),java.sql.Timestamp.from(now),java.sql.Timestamp.from(now.plusSeconds(600)),facts.toString());
   return new ApplicationSigningService.Review(token,facts,preview);
 }
 public UUID submit(UUID id,UUID challenge,AccountPrincipal confirmed,SignatureImage.Validated image){
  // A completed retry uses its original route, even if the authority has since changed.
  if(Set.of(ApplicationStatus.PENDING_DEPARTMENT_HEAD,ApplicationStatus.PENDING_APPROVING_AUTHORITY).contains(service.get(id).getStatus())){
   var existingUser=owner.lock();var existing=owned(id,existingUser);
   if(existingUser.getCredentialsVersion()!=confirmed.getCredentialsVersion())throw new org.springframework.security.access.AccessDeniedException("Your account changed.");
   if(challenge!=null&&jdbc.queryForObject("SELECT count(*) FROM leave_applicant_signatures WHERE application_id=? AND challenge_id=? AND signer_id=? AND revision=?",Long.class,id,challenge,existingUser.getId(),existing.revision)==1)return id;
   throw new MasterDataConflictException("Application already submitted.");
  }
  // Lock all related accounts in the same order as account/authority administration.
  var initialRouting=routing.resolve();var candidate=initialRouting.target();
  actor.require(RoleCode.EMPLOYEE,candidate.userId());var u=owner.lock();
  if(!u.getId().equals(confirmed.getUserId())||u.getCredentialsVersion()!=confirmed.getCredentialsVersion())
   throw new org.springframework.security.access.AccessDeniedException("Your account changed. Sign in again.");
  var a=owned(id,u);
  if(Set.of(ApplicationStatus.PENDING_DEPARTMENT_HEAD,ApplicationStatus.PENDING_APPROVING_AUTHORITY).contains(a.status)){
   if(challenge!=null&&jdbc.queryForObject("SELECT count(*) FROM leave_applicant_signatures WHERE application_id=? AND challenge_id=? AND signer_id=? AND revision=?",Long.class,id,challenge,u.getId(),a.revision)==1) return id;
   throw new MasterDataConflictException("Application already submitted.");
  }
  if(!a.isEditable())throw new MasterDataConflictException("Application cannot be submitted at this stage.");
  if(challenge==null)throw new FoundationValidationException("Start a fresh signing action.");
  var found=jdbc.queryForList("SELECT * FROM leave_signing_challenges WHERE id=? AND application_id=? AND actor_id=?",challenge,id,u.getId());
  if(found.size()!=1)throw new FoundationValidationException("Start a fresh signing action.");
  var c=found.getFirst();
  if(((Number)c.get("application_version")).longValue()!=a.version||((Number)c.get("credentials_version")).longValue()!=u.getCredentialsVersion()
    ||!((java.sql.Timestamp)c.get("expires_at")).toInstant().isAfter(clock.instant()))
   throw new MasterDataConflictException("Signing session expired or draft changed. Review and sign again.");
  var preview=service.calculate(a);requireReady(preview);availability.requireRouting();
   var facts=reviewFacts(a,u,preview);
   if(c.get("review_snapshot")==null||!c.get("intent_hash").equals(SubmissionReviewSnapshot.digest(facts)))
   throw new MasterDataConflictException("Calculation or employee facts changed. Review and sign again.");
  var lockIds=new ArrayList<UUID>();lockIds.add(candidate.id());if(initialRouting.direct())lockIds.add(initialRouting.ownHead().id());
  lockIds.stream().distinct().sorted().forEach(key->authorityRows.lockById(key).orElseThrow());
  jdbc.queryForObject("SELECT revision FROM signing_authority_guard WHERE id=1 FOR SHARE",Long.class);
  var resolvedRouting=routing.resolve();var route=resolvedRouting.target();
  if(!initialRouting.equals(resolvedRouting))throw new MasterDataConflictException("Submission routing changed. Review and sign again.");
  if(!route.id().equals(candidate.id())||route.version()!=candidate.version()||!route.userId().equals(candidate.userId()))
   throw new MasterDataConflictException("Department Head routing changed. Review and sign again.");
  if(route.userId().equals(u.getId()))throw new FoundationValidationException("Self-routing requires an alternate authority policy. Contact HR.");
  var e=u.getEmployee();var now=clock.instant();
  boolean resubmission=a.status==ApplicationStatus.RETURNED_FOR_CORRECTION;
  if(resubmission)a.revision++;
  a.directHeadAssignmentId=resolvedRouting.direct()?resolvedRouting.ownHead().id():null;
  a.directHeadVersion=resolvedRouting.direct()?resolvedRouting.ownHead().version():null;
  a.status=resolvedRouting.direct()?ApplicationStatus.PENDING_APPROVING_AUTHORITY:ApplicationStatus.PENDING_DEPARTMENT_HEAD;a.submittedAt=now;a.filingDate=LocalDate.now(clock);
  a.workingDays=preview.workingDays();a.estimatedCharge=preview.deduction().calculation().chargeableUnits();a.calculationSnapshot=snapshot(preview);a.clearanceId=preview.clearanceId();
   a.employeeNoSnapshot=text(facts,"employeeNo");a.firstNameSnapshot=text(facts,"firstName");a.lastNameSnapshot=text(facts,"lastName");a.middleNameSnapshot=text(facts,"middleName");a.suffixSnapshot=text(facts,"suffix");
   a.departmentIdSnapshot=UUID.fromString(text(facts,"departmentId"));a.departmentSnapshot=text(facts,"department");a.positionSnapshot=text(facts,"position");a.salarySnapshot=facts.get("salary").decimalValue();
   a.leaveCodeSnapshot=text(facts,"leaveCode");a.leaveNameSnapshot=text(facts,"leaveName");
  applications.saveAndFlush(a);
  UUID signatureId=UUID.randomUUID(),routeId=UUID.randomUUID();
  jdbc.update("INSERT INTO leave_applicant_signatures(id,application_id,revision,challenge_id,signer_id,signed_at,action,png,sha256,width,height) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
   signatureId,id,a.revision,challenge,u.getId(),java.sql.Timestamp.from(now),"APPLICANT_SUBMISSION",image.png(),image.hash(),SignatureImage.WIDTH,SignatureImage.HEIGHT);
  jdbc.update("INSERT INTO leave_application_routes(id,application_id,revision,authority_assignment_id,approver_id,department_id,approver_name,authority_version,routed_at,stage,authority_type) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
   routeId,id,a.revision,route.id(),route.userId(),a.departmentIdSnapshot,route.username(),route.version(),java.sql.Timestamp.from(now),resolvedRouting.stage(),resolvedRouting.direct()?"MAYOR":"DEPARTMENT_HEAD");
  for(String action:List.of(resubmission?"EMPLOYEE_RESUBMITTED":"SUBMITTED",resolvedRouting.direct()?"ROUTED_TO_APPROVING_AUTHORITY":"ROUTED_TO_DEPARTMENT_HEAD")){
   jdbc.update("INSERT INTO leave_application_events(application_id,revision,actor_id,occurred_at,action,stage,route_id,applicant_signature_id) VALUES(?,?,?,?,?,?,?,?)",id,a.revision,u.getId(),java.sql.Timestamp.from(now),action,resolvedRouting.stage(),routeId,signatureId);
   audit.record(u.getId(),"LEAVE_APPLICATION",id,action,null,Map.of("reference",a.reference,"authorityAssignmentId",route.id()));
  }
  audit.record(u.getId(),"LEAVE_APPLICATION",id,"APPLICANT_SIGNED",null,Map.of("sha256",image.hash(),"challengeId",challenge));
  return id;
 }
 private LeaveApplication owned(UUID id,UserAccount u){return applications.lockOwned(id,u.getEmployee().getId()).orElseThrow(()->new MasterDataNotFoundException("Application not found."));}
 private void requireReady(ApplicationPreview p){if(!p.ready())throw new FoundationValidationException(String.join(" ",p.blockers()));}
 private String snapshot(ApplicationPreview p){try{return json.writeValueAsString(p);}catch(java.io.IOException e){throw new IllegalStateException(e);}}
  private com.fasterxml.jackson.databind.JsonNode reviewFacts(LeaveApplication a,UserAccount user,ApplicationPreview preview){
   var type=service.types().stream().filter(t->t.id().equals(a.leaveTypeId)).findFirst().orElseThrow();
   var facts=(com.fasterxml.jackson.databind.node.ObjectNode)SubmissionReviewSnapshot.create(json,a,user.getEmployee(),type,preview,LocalDate.now(clock));
   facts.set("supporting",supporting.signingFacts(a));facts.set("routing",json.valueToTree(routing.resolve()));return facts;
  }
  private String text(com.fasterxml.jackson.databind.JsonNode facts,String key){return facts.get(key).isNull()?null:facts.get(key).asText();}
}
