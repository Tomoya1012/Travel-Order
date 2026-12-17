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
@Service @PreAuthorize("hasRole('DEPARTMENT_HEAD')") @Transactional
public class DepartmentHeadService {
    private final FoundationActor actor;
    private final JdbcTemplate jdbc;
    private final LeaveApplicationRepository applications;
    private final ObjectMapper json;
    public DepartmentHeadService(FoundationActor actor, JdbcTemplate jdbc, LeaveApplicationRepository applications, ObjectMapper json) {
        this.actor=actor; this.jdbc=jdbc; this.applications=applications; this.json=json;
    }
    public List<Map<String,Object>> inbox() {
        UUID user=actor.require(RoleCode.DEPARTMENT_HEAD);
        return jdbc.queryForList("""
            SELECT a.id,a.reference,a.first_name_snapshot,a.last_name_snapshot,a.department_snapshot,a.position_snapshot,
             a.leave_name_snapshot,a.start_date,a.end_date,a.working_days,a.estimated_charge,a.submitted_at
            FROM leave_applications a JOIN leave_application_routes r ON r.application_id=a.id AND r.revision=a.revision
            WHERE r.approver_id=? AND r.stage='DEPARTMENT_HEAD' AND a.status='PENDING_DEPARTMENT_HEAD'
            ORDER BY a.submitted_at,a.id
            """,user);
    }
    public LeaveApplication get(UUID id) {
        UUID user=actor.require(RoleCode.DEPARTMENT_HEAD);
        var a=applications.findById(id).orElseThrow(DepartmentHeadService::missing);
        route(id,a.revision,user);
        // Returned current fields can be edited by the employee; heads see the submitted revision.
        return a;
    }
    Map<String,Object> route(UUID id,int revision,UUID user) {
        var rows=jdbc.queryForList("SELECT * FROM leave_application_routes WHERE application_id=? AND revision=? AND stage='DEPARTMENT_HEAD' AND approver_id=?",id,revision,user);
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
    public byte[] signature(UUID id) {
        var a=get(id);
        return jdbc.queryForObject("SELECT png FROM leave_applicant_signatures WHERE application_id=? AND revision=?",byte[].class,id,a.revision);
    }
    static MasterDataNotFoundException missing() { return new MasterDataNotFoundException("Application not found."); }
}
