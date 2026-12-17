package gov.lgu.hrmis.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.target=13","spring.jpa.hibernate.ddl-auto=none"}) @ActiveProfiles("test")
class ApprovingAuthorityMigrationIT extends PostgresIntegrationTestSupport {
    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;

    @Test void freshSchemaMigratesThroughV13WithRequiredIntegrityGuards() {
        flyway.validate();
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("13");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(13);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_authority_decisions",Integer.class)).isZero();
        assertThat(jdbc.queryForList("""
            SELECT tgname FROM pg_trigger WHERE tgrelid IN ('leave_authority_decisions'::regclass,'leave_authority_challenges'::regclass)
             AND NOT tgisinternal ORDER BY tgname
            """,String.class)).contains("authority_evidence_complete","immutable","no_truncate");
        assertThat(jdbc.queryForObject("""
            SELECT tgdeferrable AND tginitdeferred FROM pg_trigger
             WHERE tgrelid='leave_applications'::regclass AND tgname='authority_transition_complete'
            """,Boolean.class)).isTrue();
    }
}
