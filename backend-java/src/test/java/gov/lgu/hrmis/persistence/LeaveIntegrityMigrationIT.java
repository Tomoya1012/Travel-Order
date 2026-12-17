package gov.lgu.hrmis.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.target=16","spring.jpa.hibernate.ddl-auto=none"}) @ActiveProfiles("test")
class LeaveIntegrityMigrationIT extends WorkIntegrationSupport {
    @Autowired Flyway flyway;
    @Test void populatedV16UpgradesWithoutRewritingExistingEmployees() {
        var application=java.util.UUID.randomUUID();
        var challenge=java.util.UUID.randomUUID();
        jdbc.update("INSERT INTO leave_applications(id,reference,employee_id,created_by) VALUES(?,?,?,?)",application,unique(),employee.getId(),admin.getId());
        jdbc.update("INSERT INTO leave_signing_challenges(id,application_id,actor_id,application_version,credentials_version,intent_hash,created_at,expires_at) VALUES(?,?,?,0,0,?,now(),now()+interval '10 minutes')",challenge,application,admin.getId(),"0".repeat(64));
        var drafts=jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_applications t ORDER BY id",String.class);
        var challenges=jdbc.queryForList("SELECT to_jsonb(t)::text FROM leave_signing_challenges t ORDER BY id",String.class);
        var before=jdbc.queryForList("SELECT row_to_json(t)::text FROM employees t ORDER BY id",String.class);
        var upgrade=Flyway.configure().configuration(flyway.getConfiguration()).target("17").load();
        upgrade.migrate();upgrade.validate();
        assertThat(upgrade.info().current().getVersion().toString()).isEqualTo("17");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(17);
        assertThat(jdbc.queryForList("SELECT row_to_json(t)::text FROM employees t ORDER BY id",String.class)).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_applications t ORDER BY id",String.class)).isEqualTo(drafts);
        assertThat(jdbc.queryForList("SELECT (to_jsonb(t)-'review_snapshot')::text FROM leave_signing_challenges t ORDER BY id",String.class)).isEqualTo(challenges);
        assertThat(jdbc.queryForObject("SELECT review_snapshot IS NULL FROM leave_signing_challenges WHERE id=?",Boolean.class,challenge)).isTrue();
        assertThat(jdbc.queryForObject("SELECT revision FROM employee_leave_absence_guards WHERE employee_id=?",Long.class,employee.getId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employees e LEFT JOIN employee_leave_absence_guards g ON e.id=g.employee_id WHERE g.employee_id IS NULL",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema=current_schema() AND table_name='leave_signing_challenges' AND column_name='review_snapshot' AND data_type='jsonb' AND is_nullable='YES'",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT tgname FROM pg_trigger WHERE tgrelid='leave_applications'::regclass AND NOT tgisinternal",String.class)).contains("leave_absence_conflict_guard");
        fixtures();
        assertThat(jdbc.queryForObject("SELECT revision FROM employee_leave_absence_guards WHERE employee_id=?",Long.class,employee.getId())).isZero();
    }
}
