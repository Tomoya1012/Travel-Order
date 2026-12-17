package gov.lgu.hrmis.persistence;

import java.sql.Timestamp;
import java.time.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.*;

class BusinessZoneFinalizationIT extends SignedWorkflowIntegrationSupport {
    @ParameterizedTest @CsvSource({"2026-08-31T15:59:59Z,2026-08-31","2026-08-31T16:00:00Z,2026-09-01"})
    void finalizationUsesManilaDateAndPreservesInstantAtMidnight(String instant,String expectedDate){
        clock.now=Instant.parse(instant);
        var id=approved();finish(id);
        var evidence=jdbc.queryForMap("SELECT signed_at,effective_date,transaction_id FROM leave_hr_certifications WHERE application_id=?",id);
        assertThat(((Timestamp)evidence.get("signed_at")).toInstant()).isEqualTo(clock.instant());
        assertThat(((java.sql.Date)evidence.get("effective_date")).toLocalDate()).isEqualTo(LocalDate.parse(expectedDate));
        assertThat(jdbc.queryForObject("SELECT effective_date FROM leave_transactions WHERE id=?",LocalDate.class,evidence.get("transaction_id"))).isEqualTo(LocalDate.parse(expectedDate));
        assertThat(jdbc.queryForObject("SELECT occurred_at FROM leave_application_events WHERE application_id=? AND action='HR_CERTIFIED_FINALIZED'",Timestamp.class,id).toInstant()).isEqualTo(clock.instant());
        assertThat(as(applicant,()->applications.get(id).getSubmittedAt())).isEqualTo(clock.instant());
    }
}
