package gov.lgu.hrmis.persistence;

import gov.lgu.hrmis.identity.entity.*;
import gov.lgu.hrmis.leave.account.*;
import gov.lgu.hrmis.leave.calculation.*;
import gov.lgu.hrmis.leave.calculation.policy.*;
import gov.lgu.hrmis.leave.type.LeaveTypeRepository;
import gov.lgu.hrmis.work.calendar.*;
import gov.lgu.hrmis.work.schedule.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.access.AccessDeniedException;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(LeaveCalculationIT.FixedTime.class)
class LeaveCalculationIT extends WorkIntegrationSupport {
    static final LocalDate JULY=LocalDate.of(2026,7,6); // Monday; all calendar entries below are fictional.
    static final String VERSION=CscPolicy1999.VERSION;
    @TestConfiguration static class FixedTime {
        @Bean @Primary Clock fixedBusinessClock() { return Clock.fixed(Instant.parse("2026-08-31T16:30:00Z"),ZoneId.of("Asia/Manila")); }
    }
    @Autowired LeaveCalculationService previews;
    @Autowired LeaveCreditService credits;
    @Autowired LeaveTypeRepository types;
    @Autowired OfficialCalendarService calendar;
    @Autowired MockMvc mvc;
    private final Map<UUID,CalendarDayForm> testHolidays=new LinkedHashMap<>();

    @AfterEach void cancelTestHolidays() {
        // Each test commits real transactions. Cancel its shared calendar fixtures via
        // the audited service so subsequent tests have independent calendar coverage.
        testHolidays.forEach((id,f)->{
            f.setVersion(0L);f.setActive(false);as(hr,()->calendar.save(id,f));
        });
    }

    @ParameterizedTest @CsvSource({"2.000,1.000,false","1.000,0.000,false","0.000,-1.000,true"})
    void ledgerBasedProjectionPreservesNegativeValuesAndWarns(String opening,String projected,boolean insufficient) {
        assign(standard(),START,null);var accountId=open("VL",opening,LocalDate.of(2026,6,30));
        var slId=open("SL","9.000",LocalDate.of(2026,6,30));
        var ledger=ledgerSnapshot();long accountsBefore=count("leave_accounts");
        var r=as(hr,()->deduct(JULY,JULY,Map.of()));
        assertThat(r.calculation().chargeableUnits()).isEqualByComparingTo("1.000");
        assertThat(r.projectedBalance()).isEqualByComparingTo(projected);
        assertThat(r.warnings().stream().anyMatch(w->w.contains("negative"))).isEqualTo(insufficient);
        assertThat(r.leaveType()).isEqualTo("VL");
        assertThat(ledgerSnapshot()).isEqualTo(ledger);
        assertThat(count("leave_accounts")).isEqualTo(accountsBefore);
        as(hr,()->{
            assertThat(credits.get(accountId).balance()).isEqualByComparingTo(opening);
            assertThat(credits.get(slId).balance()).isEqualByComparingTo("9.000");return null;
        });
    }
    @Test void repeatedPreviewsCannotMutateOpeningLedgerOrAudit() {
        assign(standard(),START,null);var id=open("VL","15.250",LocalDate.of(2026,6,30));
        long transactions=count("leave_transactions");long audit=count("audit_logs");
        var ledger=ledgerSnapshot();var balance=as(hr,()->credits.get(id).balance());
        String opening=jdbc.queryForObject("SELECT row_to_json(a)::text FROM leave_accounts a WHERE id=?",String.class,id);
        var first=as(hr,()->deduct(JULY,JULY.plusDays(6),Map.of(JULY,new PartialDay(new BigDecimal("0.500"),null))));
        var second=as(hr,()->deduct(JULY,JULY.plusDays(6),Map.of(JULY,new PartialDay(new BigDecimal("0.500"),null))));
        assertThat(second).isEqualTo(first);
        assertThat(first.calculation().chargeableUnits()).isEqualByComparingTo("4.500");
        assertThat(count("leave_transactions")).isEqualTo(transactions);assertThat(count("audit_logs")).isEqualTo(audit);
        assertThat(jdbc.queryForObject("SELECT row_to_json(a)::text FROM leave_accounts a WHERE id=?",String.class,id)).isEqualTo(opening);
        assertThat(ledgerSnapshot()).isEqualTo(ledger);
        assertThat(as(hr,()->credits.get(id).balance())).isEqualByComparingTo(balance);
        assertThat(as(hr,()->credits.ledger(id))).allMatch(t->t.type()==gov.lgu.hrmis.leave.transaction.TransactionType.OPENING_BALANCE);
    }
    @Test void approvedCompressedScheduleChargesTenHoursAndHalfDayProportion() {
        assign(compressed(),START,null);open("VL","15.250",LocalDate.of(2026,6,30));
        var full=as(hr,()->deduct(JULY,JULY,Map.of()));
        var half=as(hr,()->deduct(JULY,JULY,Map.of(JULY,new PartialDay(new BigDecimal("0.500"),null))));
        assertThat(full.calculation().chargeableUnits()).isEqualByComparingTo("1.250");
        assertThat(half.calculation().chargeableUnits()).isEqualByComparingTo("0.625");
        assertThat(full.calculation().perDateBreakdown().getFirst().rules()).extracting(PolicyReference::policyId).contains("CSC_RES_2600838");
    }
    @Test void holidayOnScheduledCompressedDateIsExcludedUnderConfirmedOrdinaryTreatment() {
        assign(compressed(),START,null);open("VL","10",LocalDate.of(2026,6,30));holiday(JULY.plusDays(2),JULY.minusDays(10));
        var r=as(hr,()->deduct(JULY,JULY.plusDays(4),Map.of()));
        assertThat(r.calculation().chargeableUnits()).isEqualByComparingTo("3.750");
        assertThat(r.calculation().perDateBreakdown().get(2).chargeableUnits()).isEqualByComparingTo("0");
    }
    @Test void preannouncedHolidayOnCompressedDayOffRevertsWeekToEightHoursEvenOutsideRequestedRange() {
        assign(compressed(),START,null);open("VL","10",LocalDate.of(2026,6,30));
        holiday(JULY.plusDays(4),JULY.minusDays(10)); // Friday off; preview only Monday.
        var r=as(hr,()->deduct(JULY,JULY,Map.of()));
        assertThat(r.calculation().chargeableUnits()).isEqualByComparingTo("1.000");
        assertThat(r.calculation().perDateBreakdown().getFirst().scheduledMinutes()).isEqualTo(600);
        assertThat(r.calculation().perDateBreakdown().getFirst().effectiveMinutes()).isEqualTo(480);
    }
    @Test void lateOrUnknownHolidayAnnouncementRequiresFactsRatherThanRetroactiveGuess() {
        assign(compressed(),START,null);open("VL","10",LocalDate.of(2026,6,30));holiday(JULY.plusDays(4),JULY.plusDays(1));
        var r=as(hr,()->deduct(JULY,JULY,Map.of()));
        assertThat(r.calculation().complete()).isFalse();assertThat(r.projectedBalance()).isNull();
        assertThat(r.warnings()).anyMatch(w->w.contains("declaration timing"));
    }
    @Test void scheduleChangeWithinRangeUsesEachDatesApprovedHours() {
        assign(standard(),START,LocalDate.of(2026,7,5));assign(compressed(),JULY,null);
        open("VL","10",LocalDate.of(2026,6,30));
        var r=as(hr,()->deduct(LocalDate.of(2026,7,3),JULY,Map.of()));
        assertThat(r.calculation().chargeableUnits()).isEqualByComparingTo("2.250");
    }
    @Test void minutePreviewUsesExactPrintedCscTableValue() {
        assign(standard(),START,null);open("VL","1",LocalDate.of(2026,6,30));
        var r=as(hr,()->deduct(JULY,JULY,Map.of(JULY,new PartialDay(null,30))));
        assertThat(r.calculation().chargeableUnits()).isEqualByComparingTo("0.062");
        assertThat(r.projectedBalance()).isEqualByComparingTo("0.938");
    }
    @Test void missingScheduleBalanceOrApplicabilityProducesIncompletePreview() {
        var r=as(hr,()->deduct(JULY,JULY,Map.of()));
        assertThat(r.calculation().complete()).isFalse();assertThat(r.balance().currentBalance()).isNull();assertThat(r.projectedBalance()).isNull();
        assign(standard(),START,null);open("VL","1",LocalDate.of(2026,6,30));
        var denied=as(hr,()->previews.deduction(employee.getId(),vl(),JULY,JULY,Map.of(),new DeductionContext(false,false,false),VERSION));
        assertThat(denied.calculation().complete()).isFalse();assertThat(denied.calculation().chargeableUnits()).isNull();assertThat(denied.projectedBalance()).isNull();
    }
    @Test void verifiedAccrualProjectsFromExistingAccountsWithoutPosting() {
        assign(compressed(),START,null);open("VL","15.250",LocalDate.of(2026,6,30));open("SL","30.000",LocalDate.of(2026,6,30));
        long before=count("leave_transactions");long audit=count("audit_logs");
        var ledger=ledgerSnapshot();
        var facts=monthly(LocalDate.of(2026,7,1),LocalDate.of(2026,7,31));
        var r=as(hr,()->previews.accrual(employee.getId(),facts,VERSION));
        assertThat(r.calculation().vacationEarned()).isEqualByComparingTo("1.250");
        assertThat(r.calculation().sickEarned()).isEqualByComparingTo("1.250");
        assertThat(r.projectedVacation()).isEqualByComparingTo("16.500");
        assertThat(r.projectedSick()).isEqualByComparingTo("31.250");
        assertThat(as(hr,()->previews.accrual(employee.getId(),facts,VERSION))).isEqualTo(r);
        assertThat(count("leave_transactions")).isEqualTo(before);assertThat(count("audit_logs")).isEqualTo(audit);
        assertThat(ledgerSnapshot()).isEqualTo(ledger);
        assertThat(as(hr,()->previews.accrual(employee.getId(),facts,VERSION)).vacationBalance().currentBalance()).isEqualByComparingTo("15.250");
    }
    @Test void openingOverlapAndFutureActualServiceCannotProduceProjection() {
        assign(standard(),START,null);open("VL","15",LocalDate.of(2026,6,30));open("SL","30",LocalDate.of(2026,6,30));
        var historical=as(hr,()->previews.accrual(employee.getId(),monthly(START,LocalDate.of(2026,6,30)),VERSION));
        assertThat(historical.projectedVacation()).isNull();assertThat(historical.warnings()).anyMatch(w->w.contains("overlaps"));
        var future=as(hr,()->previews.accrual(employee.getId(),monthly(LocalDate.of(2026,9,1),LocalDate.of(2026,9,30)),VERSION));
        assertThat(future.projectedVacation()).isNull();assertThat(future.warnings()).anyMatch(w->w.contains("Future actual service"));
    }
    @Test void missingServiceEvidenceBlocksAccrualWithoutChangingLedger() {
        assign(standard(),START,null);open("VL","2",LocalDate.of(2026,6,30));open("SL","3",LocalDate.of(2026,6,30));
        var ledger=ledgerSnapshot();long audit=count("audit_logs");
        var facts=new VerifiedServiceFacts(JULY.withDayOfMonth(1),JULY.withDayOfMonth(31),
            ServiceBasis.QUALIFYING_FULL_MONTHS,1,null,null,null,false,true,false,null);
        var r=as(hr,()->previews.accrual(employee.getId(),facts,VERSION));
        assertThat(r.calculation().complete()).isFalse();assertThat(r.calculation().vacationEarned()).isNull();
        assertThat(r.projectedVacation()).isNull();assertThat(r.projectedSick()).isNull();
        assertThat(r.warnings()).anyMatch(w->w.contains("authoritative service facts")&&w.contains("reference"));
        assertThat(as(hr,()->previews.accrual(employee.getId(),facts,VERSION))).isEqualTo(r);
        var missingQuantity=new VerifiedServiceFacts(facts.startDate(),facts.endDate(),facts.basis(),
            null,null,null,null,true,true,false,"Fictional evidence missing quantity");
        as(hr,()->{assertThatThrownBy(()->previews.accrual(employee.getId(),missingQuantity,VERSION))
            .isInstanceOf(gov.lgu.hrmis.leave.FoundationValidationException.class).hasMessageContaining("Full-month quantity");return null;});
        assertThat(ledgerSnapshot()).isEqualTo(ledger);assertThat(count("audit_logs")).isEqualTo(audit);
    }
    @ParameterizedTest @NullSource @ValueSource(strings={"2026-07-06"})
    void unknownOrSameDayAnnouncementCannotGuessCompressedReversion(String announced) {
        assign(compressed(),START,null);open("VL","3",LocalDate.of(2026,6,30));
        holiday(JULY.plusDays(4),announced==null?null:LocalDate.parse(announced));
        var ledger=ledgerSnapshot();
        var r=as(hr,()->deduct(JULY,JULY,Map.of()));
        assertThat(r.calculation().complete()).isFalse();assertThat(r.projectedBalance()).isNull();
        assertThat(r.warnings()).anyMatch(w->w.contains("declaration timing"));assertThat(ledgerSnapshot()).isEqualTo(ledger);
    }
    @Test void weekendHolidayDoesNotTriggerCompressedWeekdayOffReversion() {
        assign(compressed(),START,null);open("VL","3",LocalDate.of(2026,6,30));holiday(JULY.plusDays(5),JULY.minusDays(10));
        assertThat(as(hr,()->deduct(JULY,JULY,Map.of())).calculation().chargeableUnits()).isEqualByComparingTo("1.250");
    }
    @Test void compressedHolidayWeekRequiresConsistentAssignmentsOutsidePreviewRange() {
        assign(standard(),START,JULY);assign(compressed(),JULY.plusDays(1),null);
        open("VL","3",LocalDate.of(2026,6,30));holiday(JULY.plusDays(4),JULY.minusDays(10));
        var r=as(hr,()->deduct(JULY.plusDays(2),JULY.plusDays(2),Map.of()));
        assertThat(r.calculation().complete()).isFalse();assertThat(r.projectedBalance()).isNull();
        assertThat(r.warnings()).anyMatch(w->w.contains("weekly schedule"));
    }
    @Test void missingFormInputsExplainFailureAndCannotPost() throws Exception {
        var ledger=ledgerSnapshot();
        mvc.perform(post("/leave-calculations/accrual").with(user(principal(hr))).with(csrf()))
            .andExpect(status().isBadRequest()).andExpect(model().attributeHasFieldErrors("form","employeeId","startDate","endDate","basis"));
        mvc.perform(post("/leave-calculations/deduction").with(user(principal(hr))).with(csrf()))
            .andExpect(status().isBadRequest()).andExpect(model().attributeHasFieldErrors("form","employeeId","leaveTypeId","startDate","endDate"));
        assertThat(ledgerSnapshot()).isEqualTo(ledger);
    }
    @Test void philippineBusinessDateIncludesOpeningWhileUtcIsPreviousDay() {
        // Fixed UTC Aug31 16:30 is Manila Sep1; initialized Sep1 is allowed and counted now.
        var id=open("VL","15.250",LocalDate.of(2026,9,1));
        as(hr,()->{assertThat(credits.get(id).balance()).isEqualByComparingTo("15.250");return null;});
        assign(standard(),START,null);
        var r=as(hr,()->deduct(LocalDate.of(2026,9,1),LocalDate.of(2026,9,1),Map.of()));
        assertThat(r.balance().balanceAsOf()).isEqualTo(LocalDate.of(2026,9,1));
    }
    @ParameterizedTest @EnumSource(value=RoleCode.class,names="HR",mode=EnumSource.Mode.EXCLUDE)
    void otherRolesCannotReadBalancePreviewsOrCallService(RoleCode role) throws Exception {
        var actor=account(role);
        for(String path:List.of("/leave-calculations/deduction","/leave-calculations/accrual")) {
            mvc.perform(get(path).with(user(principal(actor)))).andExpect(status().isForbidden());
            mvc.perform(post(path).with(user(principal(actor))).with(csrf())).andExpect(status().isForbidden());
        }
        as(actor,()->{assertThatThrownBy(()->deduct(JULY,JULY,Map.of())).isInstanceOf(AccessDeniedException.class);return null;});
        as(actor,()->{assertThatThrownBy(()->previews.accrual(employee.getId(),monthly(JULY,JULY),VERSION)).isInstanceOf(AccessDeniedException.class);return null;});
        if(role!=RoleCode.SYSTEM_ADMIN) for(String path:List.of("/work-schedules","/schedule-assignments","/official-calendar")) {
            mvc.perform(get(path).with(user(principal(actor)))).andExpect(status().isForbidden());
            mvc.perform(post(path+"/new").with(user(principal(actor))).with(csrf())).andExpect(status().isForbidden());
        }
    }
    @Test void previewFormsRenderAndPostWithoutLedgerEffects() throws Exception {
        assign(standard(),START,null);open("VL","15.250",LocalDate.of(2026,6,30));open("SL","30",LocalDate.of(2026,6,30));
        long before=count("leave_transactions");
        for(String path:List.of("/leave-calculations/deduction","/leave-calculations/accrual")) {
            mvc.perform(get(path).with(user(principal(hr)))).andExpect(status().isOk());
            mvc.perform(post(path).with(user(principal(hr)))).andExpect(status().isForbidden());
        }
        mvc.perform(post("/leave-calculations/deduction").with(user(principal(hr))).with(csrf())
            .param("employeeId",employee.getId().toString()).param("leaveTypeId",vl().toString()).param("startDate",JULY.toString()).param("endDate",JULY.toString())
            .param("policyVersion",VERSION).param("eligibilityConfirmed","true").param("ordinaryCalendarConfirmed","true").param("calendarVerified","true"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("14.250"))).andExpect(content().string(containsString("SECTION_27_TABLE_IV")));
        mvc.perform(post("/leave-calculations/accrual").with(user(principal(hr))).with(csrf())
            .param("employeeId",employee.getId().toString()).param("startDate","2026-07-01").param("endDate","2026-07-31")
            .param("policyVersion",VERSION).param("basis","QUALIFYING_FULL_MONTHS").param("qualifyingMonths","1")
            .param("verified","true").param("eligibilityConfirmed","true").param("sourceReference","Fictional verified period"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("16.500")));
        assertThat(count("leave_transactions")).isEqualTo(before);
    }
    private UUID open(String code,String amount,LocalDate date) {
        var f=new OpeningBalanceForm();f.setEmployeeId(employee.getId());f.setLeaveTypeId(types.findByCode(code).orElseThrow().getId());
        f.setAmount(new BigDecimal(amount));f.setEffectiveDate(date);f.setVerified(true);f.setSource("FICTIONAL_TEST");f.setReference(unique());
        return as(hr,()->credits.initialize(f));
    }
    private UUID vl() { return types.findByCode("VL").orElseThrow().getId(); }
    private DeductionPreview deduct(LocalDate from,LocalDate through,Map<LocalDate,PartialDay> partials) {
        return previews.deduction(employee.getId(),vl(),from,through,partials,new DeductionContext(true,true,true),VERSION);
    }
    private VerifiedServiceFacts monthly(LocalDate start,LocalDate end) {
        return new VerifiedServiceFacts(start,end,ServiceBasis.QUALIFYING_FULL_MONTHS,1,null,null,null,true,true,false,"Fictional verified monthly service");
    }
    private void holiday(LocalDate date,LocalDate announcement) {
        var f=new CalendarDayForm();f.setDate(date);f.setName("Fictional test holiday");f.setType(CalendarDayType.REGULAR_HOLIDAY);
        f.setAnnouncedOn(announcement);f.setSourceReference("Fictional official declaration");
        var id=as(hr,()->calendar.save(null,f));testHolidays.put(id,f);
    }
    private List<String> ledgerSnapshot() {
        return jdbc.queryForList("SELECT row_to_json(t)::text FROM leave_transactions t ORDER BY id",String.class);
    }
    private long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM "+table,Long.class); }
}
