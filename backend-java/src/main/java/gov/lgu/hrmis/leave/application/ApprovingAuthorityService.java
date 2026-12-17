package gov.lgu.hrmis.leave.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.organization.MasterDataNotFoundException;
import gov.lgu.hrmis.security.FoundationActor;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads use only immutable revisions routed to this persisted, eligible account. */
@Service @PreAuthorize("hasAnyRole('MAYOR','VICE_MAYOR')") @Transactional
public class ApprovingAuthorityService {
    @org.springframework.beans.factory.annotation.Autowired private java.time.Clock clock;
    private final FoundationActor actor;
    private final JdbcTemplate jdbc;
    private final LeaveApplicationRepository applications;
    private final ObjectMapper json;
    public ApprovingAuthorityService(FoundationActor actor, JdbcTemplate jdbc, LeaveApplicationRepository applications, ObjectMapper json) {
        this.actor=actor; this.jdbc=jdbc; this.applications=applications; this.json=json;
    }
    public List<Map<String,Object>> inbox() {
        UUID user=actor.requireAny(RoleCode.MAYOR,RoleCode.VICE_MAYOR);
        return jdbc.queryForList("""
            SELECT a.id,a.reference,a.first_name_snapshot,a.last_name_snapshot,a.department_snapshot,a.position_snapshot,
             a.leave_name_snapshot,a.start_date,a.end_date,a.working_days,a.estimated_charge,a.submitted_at,h.action AS recommendation,h.remarks AS head_remarks,h.signed_at AS recommended_at
            FROM leave_applications a JOIN leave_application_routes r ON r.application_id=a.id AND r.revision=a.revision
            LEFT JOIN leave_head_actions h ON h.application_id=a.id AND h.revision=a.revision
            JOIN signing_authorities sa ON sa.id=r.authority_assignment_id AND sa.user_id=r.approver_id
             AND sa.authority_type=r.authority_type AND sa.version=r.authority_version AND sa.active
            WHERE sa.effective_from<=? AND (sa.effective_to IS NULL OR sa.effective_to>=?)
             AND EXISTS(SELECT 1 FROM user_roles ur JOIN roles role ON role.id=ur.role_id WHERE ur.user_id=r.approver_id AND role.code=r.authority_type)
             AND r.approver_id=? AND r.stage='APPROVING_AUTHORITY' AND a.status='PENDING_APPROVING_AUTHORITY'
            ORDER BY a.submitted_at,a.id
            """,java.time.LocalDate.now(clock),java.time.LocalDate.now(clock),user);
    }
    public LeaveApplication get(UUID id) {
        UUID user=actor.requireAny(RoleCode.MAYOR,RoleCode.VICE_MAYOR);
        var a=applications.findById(id).orElseThrow(ApprovingAuthorityService::missing);
        var route=route(id,a.revision,user);
        actor.require(RoleCode.valueOf((String)route.get("authority_type")));
        if(a.status==ApplicationStatus.PENDING_APPROVING_AUTHORITY)eligible(route);
        return a;
    }
    Map<String,Object> route(UUID id,int revision,UUID user) {
        var rows=jdbc.queryForList("SELECT * FROM leave_application_routes WHERE application_id=? AND revision=? AND stage='APPROVING_AUTHORITY' AND approver_id=?",id,revision,user);
        if(rows.size()!=1)throw missing();
        return rows.getFirst();
    }
    public Map<String,Object> facts(UUID id) {
        var a=get(id);
        String facts=jdbc.queryForObject("SELECT facts::text FROM leave_submission_revisions WHERE application_id=? AND revision=?",String.class,id,a.revision);
        try { return json.readValue(facts,new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){}); }
        catch(java.io.IOException e) { throw new IllegalStateException("Stored submission cannot be read.",e); }
    }
    public ApplicationPreview preview(UUID id) {
        var a=get(id);
        try { return json.readValue(a.calculationSnapshot,ApplicationPreview.class); }
        catch(java.io.IOException e) { throw new IllegalStateException("Stored calculation cannot be read.",e); }
    }
    public List<Map<String,Object>> events(UUID id) { get(id);return WorkflowHistory.events(jdbc,id); }
    public List<Map<String,Object>> documentStatuses(UUID id) {
        var application=get(id);
        return jdbc.queryForList("""
            SELECT d.category,coalesce(r.decision,'PENDING') review_status
            FROM leave_supporting_documents d LEFT JOIN leave_supporting_reviews r ON r.document_id=d.id
            WHERE d.application_id=? AND d.revision=?
              AND NOT EXISTS(SELECT 1 FROM leave_supporting_documents n WHERE n.supersedes=d.id)
            ORDER BY d.category,d.uploaded_at,d.id
            """,id,application.revision);
    }
    public Map<String,Object> decision(UUID id) { var a=get(id);return WorkflowHistory.decision(jdbc,id,a.revision); }
    public byte[] signature(UUID id) {
        var a=get(id);
        return jdbc.queryForObject("SELECT png FROM leave_applicant_signatures WHERE application_id=? AND revision=?",byte[].class,id,a.revision);
    }
    public gov.lgu.hrmis.security.AccountPrincipal principal() {
        var authentication=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if(authentication==null||!(authentication.getPrincipal() instanceof gov.lgu.hrmis.security.AccountPrincipal p))
            throw new org.springframework.security.access.AccessDeniedException("Sign in again.");
        return p;
    }
    void eligible(Map<String,Object> route) {
        Long count=jdbc.queryForObject("""
            SELECT count(*) FROM signing_authorities WHERE id=? AND user_id=? AND authority_type=? AND version=?
            AND active AND effective_from<=? AND (effective_to IS NULL OR effective_to>=?)
            """,Long.class,route.get("authority_assignment_id"),route.get("approver_id"),route.get("authority_type"),
            route.get("authority_version"),java.time.LocalDate.now(clock),java.time.LocalDate.now(clock));
        if(count!=1)throw new org.springframework.security.access.AccessDeniedException("The routed authority assignment changed or is no longer effective. Contact HR/System Admin.");
    }
    public Map<String,Object> recommendation(UUID id) {
        var a=get(id);var rows=jdbc.queryForList("SELECT id,action,remarks,signed_at,sha256 FROM leave_head_actions WHERE application_id=? AND revision=?",id,a.revision);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public byte[] headSignature(UUID id) {
        var a=get(id);var rows=jdbc.queryForList("SELECT png FROM leave_head_actions WHERE application_id=? AND revision=?",byte[].class,id,a.revision);
        if(rows.isEmpty())throw missing();return rows.getFirst();
    }
    static MasterDataNotFoundException missing() { return new MasterDataNotFoundException("Application not found."); }
}
