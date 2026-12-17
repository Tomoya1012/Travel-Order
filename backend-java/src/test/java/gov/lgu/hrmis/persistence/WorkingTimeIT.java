package gov.lgu.hrmis.persistence;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.work.calendar.*;
import gov.lgu.hrmis.work.calculation.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;
@SpringBootTest @ActiveProfiles("test")
class WorkingTimeIT extends WorkIntegrationSupport {
    @Autowired WorkingTimeCalculator calculator;
    @Autowired OfficialCalendarService calendar;
    @Test void inclusiveWorkdayWeekendAndSingleDateHaveDeterministicBreakdown() {
        assign(standard(),START,null); // Monday
        as(hr,()->{
            var full=calculator.calculate(employee.getId(),START,START.plusDays(6));
            assertThat(full.totalCalendarDays()).isEqualTo(7);assertThat(full.totalScheduledWorkHours()).isEqualByComparingTo("40");
            assertThat(full.perDateBreakdown()).filteredOn(d->d.classification()==WorkDateClassification.WORKING_DAY).hasSize(5);
            assertThat(full.perDateBreakdown()).filteredOn(d->d.classification()==WorkDateClassification.NOT_SCHEDULED).hasSize(2);
            assertThat(calculator.calculate(employee.getId(),START,START).totalScheduledWorkHours()).isEqualByComparingTo("8");
            assertThat(calculator.calculate(employee.getId(),START.plusDays(5),START.plusDays(5)).totalScheduledWorkHours()).isZero();
            assertThat(calculator.calculate(employee.getId(),START,START.plusDays(6))).isEqualTo(full);return null;
        });
    }
    @Test void holidayInMiddleExcludesWorkAndHolidayOnOffDayKeepsBothFacts() {
        assign(standard(),START,null);
        holiday(START.plusDays(2),CalendarDayType.REGULAR_HOLIDAY);
        holiday(START.plusDays(5),CalendarDayType.OTHER_NON_WORKING_DAY);
        as(hr,()->{
            var result=calculator.calculate(employee.getId(),START,START.plusDays(6));
            assertThat(result.perDateBreakdown().get(2).classification()).isEqualTo(WorkDateClassification.HOLIDAY);
            assertThat(result.perDateBreakdown().get(2).scheduledMinutes()).isEqualTo(480);
            assertThat(result.perDateBreakdown().get(5).classification()).isEqualTo(WorkDateClassification.OTHER_NON_WORKING);
            assertThat(result.perDateBreakdown().get(5).scheduledMinutes()).isZero();return null;
        });
    }
    @Test void scheduleChangeResolvesSeparateDurationsForEachDate() {
        assign(standard(),START,START.plusDays(1));assign(compressed(),START.plusDays(2),null);
        as(hr,()->{
            var r=calculator.calculate(employee.getId(),START,START.plusDays(4));
            assertThat(r.perDateBreakdown()).extracting(WorkDateFacts::scheduledMinutes).containsExactly(480,480,600,600,0);
            assertThat(r.totalScheduledWorkHours()).isEqualByComparingTo("36");return null;
        });
    }
    @Test void noApplicableScheduleDoesNotPretendWeekendOrZeroEntitlement() {
        as(hr,()->{
            var r=calculator.calculate(employee.getId(),START,START);
            assertThat(r.warnings()).isNotEmpty();assertThat(r.perDateBreakdown().getFirst().scheduledMinutes()).isNull();
            assertThat(r.perDateBreakdown().getFirst().classification()).isEqualTo(WorkDateClassification.MISSING_SCHEDULE);return null;
        });
    }
    @Test void leapDayAndAlternativeWeekendScheduleUseConfiguredDays() {
        var f=standard();f.getDays().get(3).setWorkingMinutes(360);f.getDays().get(5).setWorkingMinutes(240);
        assign(f,LocalDate.of(2024,1,1),null);
        as(hr,()->{
            var r=calculator.calculate(employee.getId(),LocalDate.of(2024,2,29),LocalDate.of(2024,3,2));
            assertThat(r.totalCalendarDays()).isEqualTo(3);
            assertThat(r.perDateBreakdown()).extracting(WorkDateFacts::scheduledMinutes).containsExactly(360,480,240);return null;
        });
    }
    @Test void invalidOrUnboundedRangesFailValidation() {
        as(hr,()->{
            assertThatThrownBy(()->calculator.calculate(employee.getId(),START,START.minusDays(1))).isInstanceOf(FoundationValidationException.class);
            assertThatThrownBy(()->calculator.calculate(employee.getId(),START,START.plusDays(366))).isInstanceOf(FoundationValidationException.class);return null;
        });
    }
    private void holiday(LocalDate date,CalendarDayType type) {
        var f=new CalendarDayForm();f.setDate(date);f.setName("Fictional non-working date");f.setType(type);f.setSourceReference("Fictional declaration");
        as(admin,()->calendar.save(null,f));
    }
}
