package gov.lgu.hrmis.leave.application;

import gov.lgu.hrmis.audit.AuditService;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.security.FoundationActor;
import java.time.Clock;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional @PreAuthorize("hasRole('HR')")
public class Form6ConfigurationService {
    private final JdbcTemplate jdbc;private final FoundationActor actor;private final AuditService audit;private final Clock clock;
    Form6ConfigurationService(JdbcTemplate jdbc,FoundationActor actor,AuditService audit,Clock clock){this.jdbc=jdbc;this.actor=actor;this.audit=audit;this.clock=clock;}
    private String text(String s){if(s==null||s.isBlank()||s.strip().length()>200||s.codePoints().anyMatch(Character::isISOControl))throw new FoundationValidationException("Verified values and reference must contain 1–200 characters without control characters.");return s.strip();}
    public List<Map<String,Object>> agency(){actor.require(RoleCode.HR);return jdbc.queryForList("SELECT * FROM form6_agency_configuration");}
    public List<Map<String,Object>> authorities(){actor.require(RoleCode.HR);return jdbc.queryForList("SELECT c.*,u.username FROM form6_authority_configuration c JOIN user_accounts u ON u.id=c.user_id ORDER BY c.printed_name");}
    public List<Map<String,Object>> candidates(){actor.require(RoleCode.HR);return jdbc.queryForList("SELECT DISTINCT u.id,u.username FROM signing_authorities s JOIN user_accounts u ON u.id=s.user_id WHERE s.active ORDER BY u.username");}
    public void saveAgency(String name,String reference,boolean verified){
        UUID user=actor.require(RoleCode.HR);if(!verified)throw new FoundationValidationException("HR verification is required.");
        jdbc.update("INSERT INTO form6_agency_configuration VALUES(1,?,?,?,?) ON CONFLICT(id) DO UPDATE SET agency_name=excluded.agency_name,verified_by=excluded.verified_by,verified_at=excluded.verified_at,reference=excluded.reference",text(name),user,Timestamp.from(clock.instant()),text(reference));
        audit.record(user,"FORM6_CONFIGURATION",user,"AGENCY_VERIFIED",null,Map.of("agencyName",text(name),"reference",text(reference)));
    }
    public void saveAuthority(UUID account,String name,String title,String reference,boolean verified){
        UUID user=actor.require(RoleCode.HR);if(!verified||account==null||candidates().stream().noneMatch(c->account.equals(c.get("id"))))throw new FoundationValidationException("Select an assigned authority and confirm verification.");
        jdbc.update("INSERT INTO form6_authority_configuration VALUES(?,?,?,?,?,?) ON CONFLICT(user_id) DO UPDATE SET printed_name=excluded.printed_name,printed_title=excluded.printed_title,verified_by=excluded.verified_by,verified_at=excluded.verified_at,reference=excluded.reference",account,text(name),text(title),user,Timestamp.from(clock.instant()),text(reference));
        audit.record(user,"FORM6_CONFIGURATION",account,"AUTHORITY_PRINTED_IDENTITY_VERIFIED",null,Map.of("printedName",text(name),"printedTitle",text(title),"reference",text(reference)));
    }
}
