package gov.lgu.hrmis.identity.bootstrap;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.identity.repository.*;
import gov.lgu.hrmis.identity.service.PasswordRules;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Not a Spring bean or HTTP service: constructed only by the opt-in non-web command. */
public final class EmergencyAccountRecovery {
    private final UserAccountRepository users; private final UserRoleRepository roles;
    private final PasswordEncoder passwords; private final AuditService audit; private final TransactionTemplate tx;
    public EmergencyAccountRecovery(UserAccountRepository users,UserRoleRepository roles,PasswordEncoder passwords,AuditService audit,PlatformTransactionManager transactions){
        this.users=users;this.roles=roles;this.passwords=passwords;this.audit=audit;this.tx=new TransactionTemplate(transactions);
    }
    public void recover(boolean enabled,String configuredDigest,String material,UUID accountId,long expectedVersion,String temporaryPassword,String reference){
        if(!enabled||SecurityContextHolder.getContext().getAuthentication()!=null
            ||configuredDigest==null||!configuredDigest.matches("[0-9a-fA-F]{64}")
            ||material==null||!material.matches("[0-9a-fA-F]{64}")||accountId==null||expectedVersion<0
            ||reference==null||reference.isBlank()||reference.length()>200)throw rejected();
        try{
            byte[] actual=MessageDigest.getInstance("SHA-256").digest(HexFormat.of().parseHex(material));
            if(!MessageDigest.isEqual(actual,HexFormat.of().parseHex(configuredDigest)))throw rejected();
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        PasswordRules.validate(temporaryPassword,temporaryPassword);
        tx.executeWithoutResult(status->{
            var found=users.lockForAccountOperation(List.of(accountId));
            if(found.size()!=1)throw rejected();var account=found.getFirst();
            if(!account.isEnabled()||account.getCredentialsVersion()!=expectedVersion
                ||roles.findAllByUser_Id(accountId).stream().noneMatch(r->Set.of(RoleCode.HR,RoleCode.SYSTEM_ADMIN).contains(r.getRole().getCode())))throw rejected();
            boolean same;try{same=passwords.matches(temporaryPassword,account.getPasswordHash());}catch(IllegalArgumentException malformed){same=false;}
            if(same)throw rejected();
            Map<String,Object> before=Map.of("credentialsVersion",account.getCredentialsVersion(),"locked",account.isAccountLocked());
            account.replacePassword(passwords.encode(temporaryPassword),true);users.saveAndFlush(account);
            audit.record(null,"USER_ACCOUNT",accountId,"EMERGENCY_ACCOUNT_RECOVERED",before,
                Map.of("credentialsVersion",account.getCredentialsVersion(),"passwordChangeRequired",true,"reference",reference.strip(),"operatorChannel","NON_WEB_MAINTENANCE"));
        });
    }
    private AccessDeniedException rejected(){return new AccessDeniedException("Emergency recovery rejected.");}
}
