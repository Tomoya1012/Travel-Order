package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.leave.account.LeaveCreditService;
import gov.lgu.hrmis.leave.account.OpeningBalanceForm;
import gov.lgu.hrmis.leave.transaction.AdjustmentForm;
import gov.lgu.hrmis.leave.transaction.TransactionType;
import java.math.BigDecimal;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"spring.flyway.target=14","spring.jpa.hibernate.ddl-auto=none"}) @ActiveProfiles("test")
class LeavePostingGuardMigrationIT extends WorkIntegrationSupport {
    @Autowired Flyway flyway;
    @Autowired LeaveCreditService credits;
    @Autowired PlatformTransactionManager transactions;

    @Test void populatedV14UpgradesWithoutRewritingLedgerAndGuardsNewPostings() {
        UUID existing=open("VL");
        var before=jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_transactions t ORDER BY id",String.class);
        var upgrade=Flyway.configure().configuration(flyway.getConfiguration()).target("15").load();
        upgrade.migrate();upgrade.validate();
        assertThat(upgrade.info().current().getVersion().toString()).isEqualTo("15");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(15);
        assertThat(jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_transactions t ORDER BY id",String.class)).isEqualTo(before);
        assertThat(revision(existing)).isZero();
        assertThat(revision(open("SL"))).isEqualTo(1);
        var adjustment=new AdjustmentForm();adjustment.setType(TransactionType.ADJUSTMENT_CREDIT);
        adjustment.setAmount(BigDecimal.ONE);adjustment.setEffectiveDate(START);adjustment.setReference(unique());adjustment.setRemarks("Fictional migration verification");
        as(hr,()->credits.adjust(existing,adjustment));
        assertThat(revision(existing)).isEqualTo(1);
        var tx=new TransactionTemplate(transactions);
        as(hr,()->tx.execute(status->{
            adjustment.setReference(unique());credits.adjust(existing,adjustment);
            assertThat(revision(existing)).isEqualTo(2);status.setRollbackOnly();return null;
        }));
        assertThat(revision(existing)).isEqualTo(1);
        assertThat(as(hr,()->credits.balance(existing,START))).isEqualByComparingTo("16.250");
    }

    private UUID open(String code) {
        var form=new OpeningBalanceForm();form.setEmployeeId(employee.getId());
        form.setLeaveTypeId(jdbc.queryForObject("SELECT id FROM leave_types WHERE code=?",UUID.class,code));
        form.setAmount(new BigDecimal("15.250"));form.setEffectiveDate(START);form.setSource("VERIFIED_IMPORT");
        form.setReference(unique());form.setRemarks("Fictional migration verification");form.setVerified(true);
        return as(hr,()->credits.initialize(form));
    }
    private long revision(UUID id) {
        return jdbc.queryForObject("SELECT revision FROM leave_account_posting_guards WHERE leave_account_id=?",Long.class,id);
    }
}
