package gov.lgu.hrmis.leave.application;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Shared read mapping; callers must authorize the application before using it. */
final class WorkflowHistory {
    private WorkflowHistory() { }
    static Map<String,Object> certification(JdbcTemplate jdbc,UUID id) {
        var rows=jdbc.queryForList("SELECT certified_charge,balance_before,balance_after,effective_date,signed_at,transaction_id,days_with_pay,days_without_pay,calculation::text AS calculation FROM leave_hr_certifications WHERE application_id=?",id);
        return rows.isEmpty()?null:rows.getFirst();
    }
    static Map<String,Object> decision(JdbcTemplate jdbc,UUID id,int revision) {
        var rows=jdbc.queryForList("SELECT action,remarks,days_with_pay,days_without_pay,other_particulars,signed_at,authority_type,sha256,allocation_mode FROM leave_authority_decisions WHERE application_id=? AND revision=?",id,revision);
        return rows.isEmpty()?null:rows.getFirst();
    }
    static List<Map<String,Object>> events(JdbcTemplate jdbc,UUID id) {
        var rows=jdbc.queryForList("SELECT id,revision,action,occurred_at,stage,remarks,head_action_id,applicant_signature_id,authority_decision_id,route_id FROM leave_application_events WHERE application_id=? ORDER BY revision,occurred_at,CASE action WHEN 'SUBMITTED' THEN 0 WHEN 'EMPLOYEE_RESUBMITTED' THEN 0 WHEN 'ROUTED_TO_DEPARTMENT_HEAD' THEN 1 WHEN 'ROUTED_TO_APPROVING_AUTHORITY' THEN 3 WHEN 'APPROVING_AUTHORITY_APPROVED' THEN 4 WHEN 'APPROVING_AUTHORITY_DISAPPROVED' THEN 4 WHEN 'ROUTED_TO_HR_CERTIFIER' THEN 5 WHEN 'HR_CERTIFIED_FINALIZED' THEN 6 ELSE 2 END,id",id);
        for(var row:rows)row.put("label",switch((String)row.get("action")) {
            case "SUBMITTED" -> "Submitted";
            case "EMPLOYEE_RESUBMITTED" -> "Corrected application resubmitted";
            case "ROUTED_TO_DEPARTMENT_HEAD" -> "Routed to Department Head";
            case "DEPARTMENT_HEAD_RECOMMENDED" -> "Department Head recommended approval";
            case "DEPARTMENT_HEAD_RECOMMENDED_DISAPPROVAL" -> "Department Head recommended disapproval";
            case "DEPARTMENT_HEAD_RETURNED" -> "Returned for correction";
            case "ROUTED_TO_APPROVING_AUTHORITY" -> "Routed to approving authority";
            case "APPROVING_AUTHORITY_APPROVED" -> "Approving authority approved";
            case "APPROVING_AUTHORITY_DISAPPROVED" -> "Approving authority disapproved";
            case "ROUTED_TO_HR_CERTIFIER" -> "Routed to HR certifier";
            case "HR_CERTIFIED_FINALIZED" -> "HR certified and finalized";
            default -> "Workflow event";
        });
        return rows;
    }
}
