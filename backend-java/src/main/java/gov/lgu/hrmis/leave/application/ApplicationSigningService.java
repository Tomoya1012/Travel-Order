package gov.lgu.hrmis.leave.application;
import gov.lgu.hrmis.security.*; import gov.lgu.hrmis.leave.FoundationValidationException;
import java.util.UUID; import org.springframework.stereotype.Service; import org.springframework.security.access.prepost.PreAuthorize;
/** Password confirmation commits independently, matching account management lockout/audit behavior. */
@Service @PreAuthorize("hasRole('EMPLOYEE')")
public class ApplicationSigningService {
 private final LeaveOwner owner; private final LeaveApplicationService applications; private final AccountAuthenticationService authentication;
 private final ApplicationSubmissionWriter writer; private final SignatureImage images;
 public ApplicationSigningService(LeaveOwner owner,LeaveApplicationService applications,AccountAuthenticationService authentication,ApplicationSubmissionWriter writer,SignatureImage images) {
 this.owner=owner;this.applications=applications;this.authentication=authentication;this.writer=writer;this.images=images;
 }
  public UUID prepare(UUID id,long version){return writer.prepare(id,version);}
  public record Review(UUID challenge,com.fasterxml.jackson.databind.JsonNode facts,ApplicationPreview preview) {}
  public Review prepareReview(UUID id,long version){return writer.prepareReview(id,version);}
 public UUID submit(UUID id,UUID challenge,String password,byte[] signature,String contentType){
  applications.get(id);var session=owner.principal();
  if(password==null||password.isBlank()||password.length()>128)throw new FoundationValidationException("Enter your current password.");
  var validated=images.validate(signature,contentType);
  var confirmed=authentication.confirmPassword(session.getUsername(),password).orElseThrow(()->new FoundationValidationException("Password confirmation failed. Sign in again if your account is locked."));
  if(!session.getUserId().equals(confirmed.getUserId())||session.getCredentialsVersion()!=confirmed.getCredentialsVersion())
   throw new org.springframework.security.access.AccessDeniedException("Your session changed. Sign in again.");
  return writer.submit(id,challenge,confirmed,validated);
 }
}
