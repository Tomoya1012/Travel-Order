package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.security.*;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/** Authentication failures commit according to the existing lockout/audit policy; workflow success is atomic. */
@Service @PreAuthorize("hasAnyRole('MAYOR','VICE_MAYOR')")
public class ApprovingAuthoritySigningService {
    private final ApprovingAuthorityService views;
    private final ApprovingAuthorityWriter writer;
    private final AccountAuthenticationService authentication;
    private final SignatureImage images;
    public ApprovingAuthoritySigningService(ApprovingAuthorityService views,ApprovingAuthorityWriter writer,AccountAuthenticationService authentication,SignatureImage images) {
        this.views=views;this.writer=writer;this.authentication=authentication;this.images=images;
    }
    public UUID prepare(UUID id,AuthorityDecisionForm form) { return writer.prepare(id,form); }
    public Map<String,Object> challenge(UUID id,UUID token) { return writer.challenge(id,token); }
    public UUID commit(UUID id,UUID token,String password,byte[] png,String contentType) {
        views.get(id);
        var principal=SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if(!(principal instanceof AccountPrincipal session))throw new AccessDeniedException("Sign in again.");
        if(password==null||password.isBlank()||password.length()>128)throw new FoundationValidationException("Enter your current password.");
        var image=images.validate(png,contentType);
        var confirmed=authentication.confirmPassword(session.getUsername(),password)
            .orElseThrow(()->new FoundationValidationException("Password confirmation failed. Sign in again if your account is locked."));
        if(!session.getUserId().equals(confirmed.getUserId())||session.getCredentialsVersion()!=confirmed.getCredentialsVersion())
            throw new AccessDeniedException("Your session changed. Sign in again.");
        return writer.commit(id,token,confirmed,image);
    }
}
