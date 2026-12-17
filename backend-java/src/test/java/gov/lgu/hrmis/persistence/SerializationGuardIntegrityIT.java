package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.identity.entity.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest @ActiveProfiles("test")
class SerializationGuardIntegrityIT extends WorkIntegrationSupport {
    @Autowired PlatformTransactionManager transactions;
    @Autowired org.flywaydb.core.Flyway flyway;
    @ParameterizedTest @ValueSource(strings={"signing_authority_guard","employee_schedule_guard","leave_account_posting_guards"})
    void guardTruncationIsRejected(String table){
        assertThatThrownBy(()->jdbc.execute("TRUNCATE "+table)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @ParameterizedTest @ValueSource(strings={"signing_authority_guard","employee_schedule_guard"})
    void singletonDeletionIsRejected(String table){
        assertThatThrownBy(()->jdbc.update("DELETE FROM "+table+" WHERE id=1")).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE id=1",Integer.class)).isEqualTo(1);
    }
    UUID insert(String kind,UUID target,LocalDate from,LocalDate through){
        UUID id=UUID.randomUUID();
        if(kind.equals("authority"))jdbc.update("INSERT INTO signing_authorities(id,authority_type,user_id,department_id,effective_from,effective_to) VALUES(?,'DEPARTMENT_HEAD',?,?,?,?)",id,target,employee.getDepartment().getId(),from,through);
        else jdbc.update("INSERT INTO employee_schedule_assignments(id,employee_id,schedule_id,effective_from,effective_to,created_by) VALUES(?,?,?,?,?,?)",id,employee.getId(),target,from,through,admin.getId());
        return id;
    }
    UUID target(String kind){return kind.equals("authority")?account(RoleCode.DEPARTMENT_HEAD).getId():as(admin,()->schedules.save(null,standard()));}
    @ParameterizedTest @CsvSource({"authority,false","authority,true","schedule,false","schedule,true"})
    void missingGuardRejectsEvenOtherwiseValidOrOverlappingWrites(String kind,boolean overlap){
        UUID target=target(kind);String table=kind.equals("authority")?"signing_authority_guard":"employee_schedule_guard";
        if(overlap)insert(kind,target,START,null);
        long revision=jdbc.queryForObject("SELECT revision FROM "+table+" WHERE id=1",Long.class);
        // Simulate pre-upgrade damage; DDL and row deletion roll back with the test.
        assertThatThrownBy(()->new TransactionTemplate(transactions).execute(status->{
            status.setRollbackOnly();
            jdbc.execute("ALTER TABLE "+table+" DISABLE TRIGGER serialization_guard_no_delete");
            jdbc.update("DELETE FROM "+table+" WHERE id=1");
            return insert(kind,target,START,null);
        })).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("serialization guard missing");
        assertThat(jdbc.queryForObject("SELECT revision FROM "+table+" WHERE id=1",Long.class)).isEqualTo(revision);
        assertThatThrownBy(()->jdbc.update("DELETE FROM "+table+" WHERE id=1")).isInstanceOf(DataIntegrityViolationException.class);
    }
    @ParameterizedTest @ValueSource(strings={"authority","schedule"})
    void concurrentOverlappingWritersHaveOneWinner(String kind)throws Exception{
        UUID one=target(kind),two=target(kind);
        var results=parallel(()->tryInsert(kind,one),()->tryInsert(kind,two));
        assertThat(results.stream().filter(Objects::nonNull)).hasSize(1);
    }
    UUID tryInsert(String kind,UUID target){try{return insert(kind,target,START,null);}catch(DataAccessException e){return null;}}
    @ParameterizedTest @ValueSource(strings={"authority","schedule"})
    void adjacentNonOverlappingAssignmentsRemainValid(String kind){
        UUID target=target(kind);
        assertThat(insert(kind,target,START,START.plusDays(2))).isNotNull();
        assertThat(insert(kind,target,START.plusDays(3),null)).isNotNull();
    }
    @Test void freshSchemaHasBothRequiredSingletons(){
        flyway.validate();
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("20");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IS NOT NULL",Integer.class)).isEqualTo(20);
        for(String table:List.of("signing_authority_guard","employee_schedule_guard"))
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+table+" WHERE id=1",Integer.class)).isEqualTo(1);
    }
}
