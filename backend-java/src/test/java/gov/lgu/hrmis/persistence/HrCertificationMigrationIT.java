package gov.lgu.hrmis.persistence;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.target=14","spring.jpa.hibernate.ddl-auto=none"}) @ActiveProfiles("test")
class HrCertificationMigrationIT extends PostgresIntegrationTestSupport {
    @Autowired Flyway flyway; @Autowired JdbcTemplate jdbc;
    @Test void freshSchemaMigratesThroughV14WithFinalizationGuards() {
        flyway.validate();assertThat(flyway.info().current().getVersion().toString()).isEqualTo("14");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(14);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_hr_certifications",Integer.class)).isZero();
        assertThat(jdbc.queryForList("SELECT tgname FROM pg_trigger WHERE tgdeferrable AND tginitdeferred",String.class))
            .contains("hr_transition_complete","hr_evidence_complete","finalization_deduction_complete");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE schemaname=current_schema() AND indexname='leave_finalization_reference'",Integer.class)).isEqualTo(1);
    }
}
