package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.application.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.*;

class WorkflowEventIntegrityIT extends SignedWorkflowIntegrationSupport {
    @Test void directReturnedEventWithoutEvidenceIsRejected(){
        UUID id=submitted();
        assertThatThrownBy(()->jdbc.update("INSERT INTO leave_application_events(application_id,revision,actor_id,occurred_at,action,stage) VALUES(?,0,?,now(),'DEPARTMENT_HEAD_RETURNED','DEPARTMENT_HEAD')",id,head.getId()))
            .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("exactly one action-specific evidence");
        assertThat(count("leave_application_events",id)).isEqualTo(2);
    }
    // Corrupt the actual SQL insert before production validation, so every test
    // supplies otherwise valid evidence and cannot pass on a duplicate-event key.
    void corrupt(String action,String sql){
        jdbc.execute("CREATE FUNCTION f05_corrupt_event() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.action='"+action+"' THEN "+sql+"; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER a_f05_corrupt_event BEFORE INSERT ON leave_application_events FOR EACH ROW EXECUTE FUNCTION f05_corrupt_event()");
    }
    void removeCorruption(){jdbc.execute("DROP TRIGGER a_f05_corrupt_event ON leave_application_events");jdbc.execute("DROP FUNCTION f05_corrupt_event()");}
    void rejected(String action,String sql,Runnable operation,String message){
        var before=new LinkedHashMap<String,List<String>>();
        for(String table:List.of("leave_applications","leave_applicant_signatures","leave_head_actions","leave_authority_decisions","leave_hr_certifications","leave_application_events","leave_application_routes","leave_transactions"))before.put(table,rows(table));
        var auditBefore=rows("audit_logs");
        var auditKeys=jdbc.queryForList("SELECT id,action,entity_type,entity_id,actor_user_id FROM audit_logs");
        corrupt(action,sql);
        try {assertThatThrownBy(operation::run).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining(message);}
        finally{removeCorruption();}
        before.forEach((table,values)->assertThat(rows(table)).as(table+" rolls back").isEqualTo(values));
        assertThat(rows("audit_logs")).containsAll(auditBefore);
        var addedAudit=jdbc.queryForList("SELECT id,action,entity_type,entity_id,actor_user_id FROM audit_logs");
        addedAudit.removeAll(auditKeys);
        // Password confirmation is an earlier committed transaction. No workflow
        // audit may survive; exactly its successful reauthentication is retained.
        assertThat(addedAudit).singleElement().satisfies(row->{
            assertThat(row.get("action")).isEqualTo("REAUTHENTICATION_SUCCESS");
            assertThat(row.get("entity_type")).isEqualTo("USER_ACCOUNT");
            assertThat(row.get("entity_id")).isEqualTo(row.get("actor_user_id"));
            assertThat(row.get("actor_user_id")).isIn(head.getId(),mayor.getId(),certifier.getId());
        });
    }
    @ParameterizedTest @ValueSource(strings={"actor","timestamp","evidenceType","action","revision","route","application"})
    void recommendationEventMustMatchItsEvidence(String field){
        UUID id=submitted(),other=submitted();
        String sql=switch(field){
            case "actor" -> "NEW.actor_id='"+applicant.getId()+"'::uuid";
            case "timestamp" -> "NEW.occurred_at=NEW.occurred_at+interval '1 second'";
            case "evidenceType" -> "NEW.head_action_id=NULL; SELECT id INTO NEW.applicant_signature_id FROM leave_applicant_signatures WHERE application_id=NEW.application_id";
            case "action" -> "NEW.action='DEPARTMENT_HEAD_RETURNED'";
            case "revision" -> "NEW.revision=1";
            case "route" -> "SELECT id INTO NEW.route_id FROM leave_application_routes WHERE application_id='"+other+"'::uuid AND stage='DEPARTMENT_HEAD'";
            case "application" -> "NEW.application_id='"+other+"'::uuid";
            default -> throw new IllegalArgumentException();
        };
        rejected("DEPARTMENT_HEAD_RECOMMENDED",sql,()->recommend(id,HeadDecision.FOR_APPROVAL),"Workflow event");
        assertThat(state(id)).isEqualTo("PENDING_DEPARTMENT_HEAD");
    }
    @ParameterizedTest @ValueSource(strings={"actor","action","evidenceType"})
    void approvingDecisionEventMustMatchItsEvidence(String field){
        UUID id=routed();
        String sql=switch(field){
            case "actor" -> "NEW.actor_id='"+head.getId()+"'::uuid";
            case "action" -> "NEW.action='APPROVING_AUTHORITY_DISAPPROVED'";
            default -> "NEW.authority_decision_id=NULL; SELECT id INTO NEW.head_action_id FROM leave_head_actions WHERE application_id=NEW.application_id";
        };
        rejected("APPROVING_AUTHORITY_APPROVED",sql,()->decide(id,AuthorityDecision.APPROVE),"Workflow event");
        assertThat(state(id)).isEqualTo("PENDING_APPROVING_AUTHORITY");
    }
    @ParameterizedTest @ValueSource(strings={"actor","timestamp","missing"})
    void finalizationEventMismatchRollsBackEvidenceAndDeduction(String field){
        UUID id=approved();
        String sql=switch(field){
            case "actor" -> "NEW.actor_id='"+head.getId()+"'::uuid";
            case "timestamp" -> "NEW.occurred_at=NEW.occurred_at+interval '1 second'";
            default -> "NEW.hr_certification_id=NULL";
        };
        rejected("HR_CERTIFIED_FINALIZED",sql,()->finish(id),"HR event");
        assertThat(state(id)).isEqualTo("PENDING_HR_CERTIFICATION");
    }
    @Test void directImpossibleEventAfterFinalizationIsRejected(){
        UUID id=approved();finish(id);var before=rows("leave_application_events");
        assertThatThrownBy(()->jdbc.update("INSERT INTO leave_application_events(application_id,revision,actor_id,occurred_at,action,stage) VALUES(?,0,?,now(),'DEPARTMENT_HEAD_RETURNED','DEPARTMENT_HEAD')",id,head.getId()))
            .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("application state or revision");
        assertThat(rows("leave_application_events")).isEqualTo(before);
    }
    @Test void validReturnResubmitAndCompleteHistoryRemainAppendOnly(){
        UUID id=submitted();recommend(id,HeadDecision.RETURN_FOR_CORRECTION);
        var original=rows("leave_application_events");resubmit(id);
        recommend(id,HeadDecision.FOR_DISAPPROVAL);decide(id,AuthorityDecision.APPROVE);finish(id);
        assertThat(state(id)).isEqualTo("FINALIZED");assertThat(count("leave_application_events",id)).isEqualTo(10);
        assertThat(rows("leave_application_events")).containsAll(original);
        assertThatThrownBy(()->jdbc.update("UPDATE leave_application_events SET remarks='changed' WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("DELETE FROM leave_application_events WHERE application_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @Test void validDisapprovalHistoryRemainsTerminal(){
        UUID id=routed();decide(id,AuthorityDecision.DISAPPROVE);
        assertThat(state(id)).isEqualTo("DISAPPROVED");assertThat(count("leave_application_events",id)).isEqualTo(5);
    }
    @ParameterizedTest @ValueSource(strings={"timestamp","action","missing"})
    void applicantEventMustMatchItsSubmission(String field){
        String sql=switch(field){
            case "timestamp" -> "NEW.occurred_at=NEW.occurred_at+interval '1 second'";
            case "action" -> "NEW.action='EMPLOYEE_RESUBMITTED'";
            default -> "NEW.applicant_signature_id=NULL";
        };
        // Save/sign are separate transactions; retain the newly saved draft on failure.
        corrupt("SUBMITTED",sql);
        try{assertThatThrownBy(this::submitted).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("Workflow event");}
        finally{removeCorruption();}
        assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_applicant_signatures s JOIN leave_applications a ON a.id=s.application_id WHERE a.employee_id=?",Long.class,employee.getId())).isZero();
    }
}
