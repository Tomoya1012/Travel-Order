package gov.lgu.hrmis.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.target=16","spring.jpa.hibernate.ddl-auto=none"}) @ActiveProfiles("test")
class Form6MigrationIT extends PostgresIntegrationTestSupport {
    @Autowired Flyway flyway; @Autowired JdbcTemplate jdbc;
    @Test void freshSchemaMigratesThroughV16WithImmutableDocumentGuards() {
        flyway.validate();assertThat(flyway.info().current().getVersion().toString()).isEqualTo("16");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(16);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM leave_form6_documents",Integer.class)).isZero();
        assertThat(jdbc.queryForList("SELECT tgname FROM pg_trigger WHERE tgrelid='leave_form6_documents'::regclass AND NOT tgisinternal",String.class))
            .containsExactlyInAnyOrder("form6_document_valid","form6_document_immutable","form6_document_no_truncate");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_constraint WHERE conrelid='leave_form6_documents'::regclass AND contype='u'",Integer.class)).isEqualTo(2);
    }
}
