package gov.lgu.hrmis.persistence;
import gov.lgu.hrmis.identity.entity.RoleCode;
import gov.lgu.hrmis.work.calendar.*;
import gov.lgu.hrmis.organization.MasterDataConflictException;
import jakarta.validation.ConstraintViolationException;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import static org.assertj.core.api.Assertions.*;
@SpringBootTest @ActiveProfiles("test")
class OfficialCalendarIT extends WorkIntegrationSupport {
    @Autowired OfficialCalendarService calendar;
    @ParameterizedTest @EnumSource(value=RoleCode.class,names={"HR","SYSTEM_ADMIN"},mode=EnumSource.Mode.EXCLUDE)
    void normalRolesCannotMaintainOfficialCalendar(RoleCode role) {
        as(account(role),()->{assertThatThrownBy(()->calendar.save(null,form())).isInstanceOf(AccessDeniedException.class);return null;});
    }
    @Test void nationalAndLguEntriesAreAuditedAndDuplicateActiveScopeIsRejected() {
        var form=form();var id=as(hr,()->calendar.save(null,form));
        as(admin,()->{
            assertThatThrownBy(()->calendar.save(null,form)).isInstanceOf(DataIntegrityViolationException.class);
            form.setScope(CalendarScope.NATIONAL);calendar.save(null,form);
            assertThat(calendar.between(form.getDate(),form.getDate())).hasSize(2);return null;
        });
        assertThat(events(id,"OFFICIAL_CALENDAR")).isEqualTo(1);
    }
    @Test void cancelledRecordRemainsInHistoryAndNewActiveReplacementIsAllowed() {
        var form=form();var id=as(admin,()->calendar.save(null,form));form.setVersion(0L);form.setActive(false);
        as(hr,()->{
            calendar.save(id,form);assertThat(calendar.between(form.getDate(),form.getDate())).isEmpty();
            assertThat(calendar.list()).extracting(CalendarDayView::id).contains(id);
            assertThatThrownBy(()->calendar.save(id,form)).isInstanceOf(MasterDataConflictException.class);
            form.setActive(true);calendar.save(null,form);return null;
        });
        assertThat(events(id,"OFFICIAL_CALENDAR")).isEqualTo(2);
        assertThatThrownBy(()->jdbc.update("DELETE FROM official_calendar_days WHERE id=?",id)).isInstanceOf(DataIntegrityViolationException.class);
    }
    @Test void validationAndAuditFailureCannotCreateCalendarEntries() {
        var form=form();form.setSourceReference("");
        as(admin,()->{assertThatThrownBy(()->calendar.save(null,form)).isInstanceOf(ConstraintViolationException.class);return null;});
        form.setSourceReference("Fictional authority");
        jdbc.execute("ALTER TABLE audit_logs ADD CONSTRAINT calendar_test_failure CHECK(entity_type<>'OFFICIAL_CALENDAR') NOT VALID");
        try {
            as(hr,()->{assertThatThrownBy(()->calendar.save(null,form)).isInstanceOf(DataIntegrityViolationException.class);
                assertThat(calendar.between(form.getDate(),form.getDate())).isEmpty();return null;});
        } finally { jdbc.execute("ALTER TABLE audit_logs DROP CONSTRAINT calendar_test_failure"); }
    }
    @Test void concurrentDuplicateHolidaysHaveOneWinner() throws Exception {
        var f=form();
        assertThat(parallel(()->insert(f),()->insert(f)).stream().filter(Objects::nonNull)).hasSize(1);
    }
    private UUID insert(CalendarDayForm f) {
        var id=UUID.randomUUID();
        try { jdbc.update("INSERT INTO official_calendar_days(id,calendar_date,name,day_type,scope,source_reference,created_by) VALUES (?,?,?,'REGULAR_HOLIDAY','LGU',?,?)",
            id,f.getDate(),f.getName(),f.getSourceReference(),admin.getId());return id; }
        catch(DataIntegrityViolationException conflict) { return null; }
    }
    private CalendarDayForm form() {
        var f=new CalendarDayForm();f.setDate(START.plusDays(Math.floorMod(employee.getId().hashCode(),100000)));
        f.setName("Fictional holiday");f.setType(CalendarDayType.REGULAR_HOLIDAY);f.setSourceReference("Fictional proclamation");return f;
    }
}
