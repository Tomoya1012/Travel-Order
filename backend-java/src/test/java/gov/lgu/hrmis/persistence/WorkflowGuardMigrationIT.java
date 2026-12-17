package gov.lgu.hrmis.persistence;

import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.target=17","spring.jpa.hibernate.ddl-auto=none"})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class WorkflowGuardMigrationIT extends SignedWorkflowIntegrationSupport {
    @Autowired Flyway flyway;
    @ParameterizedTest @ValueSource(strings={"preserve","backfill"})
    void populatedV17UpgradePreservesHistoryAndRequiredGuards(String mode){
        var id=legacy().approved("VL",DAY);legacy().finish(id);
        var before=new LinkedHashMap<String,List<String>>();
        for(String table:List.of("leave_applications","leave_submission_revisions","leave_applicant_signatures","leave_head_actions","leave_authority_decisions","leave_hr_certifications","leave_application_events","leave_transactions","signing_authorities","employee_schedule_assignments"))before.put(table,rows(table));
        var guards=List.of("signing_authority_guard","employee_schedule_guard");
        var revisions=new HashMap<String,Long>();
        for(String table:guards){
            revisions.put(table,jdbc.queryForObject("SELECT revision FROM "+table+" WHERE id=1",Long.class));
            if(mode.equals("backfill"))jdbc.update("DELETE FROM "+table);
        }
        if(mode.equals("backfill"))jdbc.update("DELETE FROM leave_account_posting_guards");
        var upgrade=Flyway.configure().configuration(flyway.getConfiguration()).target("18").load();
        upgrade.migrate();upgrade.validate();
        assertThat(upgrade.info().current().getVersion().toString()).isEqualTo("18");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(18);
        before.forEach((table,values)->assertThat(rows(table)).as(table+" is preserved").isEqualTo(values));
        for(String table:guards){
            assertThat(jdbc.queryForObject("SELECT revision FROM "+table+" WHERE id=1",Long.class)).isEqualTo(mode.equals("backfill")?0L:revisions.get(table));
            assertThatThrownBy(()->jdbc.update("DELETE FROM "+table)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_accounts a LEFT JOIN leave_account_posting_guards g ON g.leave_account_id=a.id WHERE g.leave_account_id IS NULL",Integer.class)).isZero();
        assertThatThrownBy(()->jdbc.update("DELETE FROM leave_account_posting_guards")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        // New writes must still pass after upgrading populated finalized history.
        fixtures();signedWorkflowFixtures();var fresh=legacy().approved("VL",DAY);legacy().finish(fresh);
        assertThat(state(fresh)).isEqualTo("FINALIZED");
    }
}
