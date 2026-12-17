package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import gov.lgu.hrmis.work.schedule.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest @ActiveProfiles("test")
class WorkScheduleIT extends WorkIntegrationSupport {
    @Test void hrAndAdminCreateVersionedAuditedSchedules() {
        for(var actor:List.of(admin,hr)) as(actor,()->{
            var form=standard();var id=schedules.save(null,form);
            assertThat(schedules.get(id).days()).hasSize(5);
            form.setVersion(0L);form.setName("Revised fictional schedule");schedules.save(id,form);
            assertThat(schedules.get(id).version()).isEqualTo(1);
            assertThatThrownBy(()->schedules.save(id,form)).isInstanceOf(MasterDataConflictException.class);
            assertThat(events(id,"WORK_SCHEDULE")).isEqualTo(2);return null;
        });
    }
    @ParameterizedTest @EnumSource(value=RoleCode.class,names={"HR","SYSTEM_ADMIN"},mode=EnumSource.Mode.EXCLUDE)
    void ordinaryRolesCannotConfigureSchedulesOrAssignments(RoleCode role) {
        as(account(role),()->{
            assertThatThrownBy(()->schedules.save(null,standard())).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(()->assignments.save(null,new ScheduleAssignmentForm())).isInstanceOf(AccessDeniedException.class);return null;
        });
    }
    @Test void inactiveScheduleCannotReceiveNewAssignmentButOldAssignmentResolves() {
        var form=standard();var id=assign(form,START,null);form.setVersion(0L);form.setActive(false);
        as(admin,()->{
            schedules.save(id,form);
            assertThat(assignments.resolve(employee.getId(),START)).isPresent();
            assertThatThrownBy(()->assignments.save(null,assignment(id,START.plusYears(1),null))).isInstanceOf(FoundationValidationException.class);return null;
        });
    }
    @Test void assignmentBoundariesHistoricalFutureAndExpiredPeriodsResolve() {
        var id=assign(standard(),START,START.plusDays(10));
        as(hr,()->{
            assertThat(assignments.resolve(employee.getId(),START.minusDays(1))).isEmpty();
            assertThat(assignments.resolve(employee.getId(),START)).get().extracting(ScheduleView::id).isEqualTo(id);
            assertThat(assignments.resolve(employee.getId(),START.plusDays(10))).isPresent();
            assertThat(assignments.resolve(employee.getId(),START.plusDays(11))).isEmpty();return null;
        });
        var future=assign(compressed(),START.plusYears(1),null);
        as(hr,()->{assertThat(assignments.resolve(employee.getId(),START.plusYears(1))).get().extracting(ScheduleView::id).isEqualTo(future);return null;});
    }
    @Test void inactiveScheduleCannotBeExtendedOrReactivatedInServiceOrSql() {
        var f=standard();var scheduleId=as(admin,()->schedules.save(null,f));
        var a=assignment(scheduleId,START,START.plusDays(10));var id=as(admin,()->assignments.save(null,a));
        f.setVersion(0L);f.setActive(false);as(admin,()->schedules.save(scheduleId,f));
        a.setVersion(0L);a.setEffectiveTo(null);
        as(admin,()->{assertThatThrownBy(()->assignments.save(id,a)).isInstanceOf(FoundationValidationException.class);return null;});
        assertThatThrownBy(()->jdbc.update("UPDATE employee_schedule_assignments SET effective_to=NULL WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("INSERT INTO employee_schedule_assignments(employee_id,schedule_id,effective_from,created_by) VALUES (?,?,?,?)",
            employee.getId(),scheduleId,START.plusYears(2),admin.getId())).isInstanceOf(DataIntegrityViolationException.class);
        a.setEffectiveTo(START.plusDays(5));as(admin,()->assignments.save(id,a)); // Historical shortening remains possible.
        a.setVersion(1L);a.setActive(false);as(admin,()->assignments.save(id,a));
        a.setVersion(2L);a.setActive(true);
        as(admin,()->{assertThatThrownBy(()->assignments.save(id,a)).isInstanceOf(FoundationValidationException.class);return null;});
        assertThatThrownBy(()->jdbc.update("UPDATE employee_schedule_assignments SET active=TRUE WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(events(id,"EMPLOYEE_SCHEDULE")).isEqualTo(3);
    }
    @Test void overlappingAssignmentRejectedAndAdjacentChangeAllowed() {
        var first=assign(standard(),START,START.plusDays(10));
        as(admin,()->{
            assertThatThrownBy(()->assignments.save(null,assignment(first,START.plusDays(10),null))).isInstanceOf(DataIntegrityViolationException.class);
            var second=schedules.save(null,compressed());assignments.save(null,assignment(second,START.plusDays(11),null));
            assertThat(assignments.resolve(employee.getId(),START.plusDays(11))).get().extracting(ScheduleView::kind).isEqualTo(ScheduleKind.COMPRESSED_FOUR_DAY);return null;
        });
    }
    @Test void assignmentEndDatePreservesIdentityAndHistory() {
        as(admin,()->{
            var schedule=schedules.save(null,standard());var f=assignment(schedule,START,null);var id=assignments.save(null,f);
            f.setVersion(0L);f.setEffectiveTo(START.plusDays(5));assignments.save(id,f);
            assertThat(assignments.list()).extracting(ScheduleAssignmentView::id).contains(id);
            assertThat(events(id,"EMPLOYEE_SCHEDULE")).isEqualTo(2);
            f.setVersion(1L);f.setEffectiveFrom(START.plusDays(1));
            assertThatThrownBy(()->assignments.save(id,f)).isInstanceOf(FoundationValidationException.class);return null;
        });
    }
    @Test void assignedScheduleDefinitionIsFrozenInServiceAndSql() {
        var f=standard();var id=assign(f,START,null);f.setVersion(0L);f.getDays().getFirst().setWorkingMinutes(420);
        as(admin,()->{assertThatThrownBy(()->schedules.save(id,f)).isInstanceOf(FoundationValidationException.class);return null;});
        assertThatThrownBy(()->jdbc.update("UPDATE work_schedule_days SET working_minutes=420 WHERE schedule_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE work_schedules SET name='Replacement' WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->jdbc.update("DELETE FROM employee_schedule_assignments WHERE schedule_id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @Test void invalidDurationDatesAndCompressedShapeAreRejected() {
        var f=standard();f.getDays().getFirst().setStartTime(LocalTime.of(9,0));f.getDays().getFirst().setEndTime(LocalTime.of(10,0));
        as(admin,()->{assertThatThrownBy(()->schedules.save(null,f)).isInstanceOf(FoundationValidationException.class);return null;});
        var c=compressed();c.getDays().getFirst().setWorkingMinutes(480);
        as(admin,()->{assertThatThrownBy(()->schedules.save(null,c)).isInstanceOf(FoundationValidationException.class);return null;});
        var id=as(admin,()->schedules.save(null,standard()));
        as(admin,()->{assertThatThrownBy(()->assignments.save(null,assignment(id,START,START.minusDays(1)))).isInstanceOf(FoundationValidationException.class);return null;});
    }
    @Test void failedAuditRollsBackScheduleAndAssignment() {
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT work_test_failure CHECK(entity_type<>'WORK_SCHEDULE') NOT VALID");
        try { as(admin,()->{assertThatThrownBy(()->schedules.save(null,standard())).isInstanceOf(DataIntegrityViolationException.class);return null;}); }
        finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT work_test_failure"); }
        var id=as(admin,()->schedules.save(null,standard()));
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT work_test_failure CHECK(entity_type<>'EMPLOYEE_SCHEDULE') NOT VALID");
        try { as(admin,()->{assertThatThrownBy(()->assignments.save(null,assignment(id,START,null))).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(assignments.resolve(employee.getId(),START)).isEmpty();return null;}); }
        finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT work_test_failure"); }
    }
    @Test void concurrentSqlAssignmentsCannotOverlap() throws Exception {
        var first=as(admin,()->schedules.save(null,standard()));var second=as(admin,()->schedules.save(null,compressed()));
        assertThat(parallel(()->insert(first),()->insert(second)).stream().filter(Objects::nonNull)).hasSize(1);
    }
    private UUID insert(UUID schedule) {
        UUID id=UUID.randomUUID();
        try { jdbc.update("INSERT INTO employee_schedule_assignments(id,employee_id,schedule_id,effective_from,created_by) VALUES (?,?,?,?,?)",
            id,employee.getId(),schedule,START,admin.getId());return id; }
        catch(DataIntegrityViolationException conflict) { return null; }
    }
}
