package gov.lgu.hrmis.api;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import gov.lgu.hrmis.leave.FoundationValidationException;
import gov.lgu.hrmis.leave.calculation.policy.CscPolicy1999;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/leave")
public class LeaveCalculatorApiController {
    private static final BigDecimal ZERO = new BigDecimal("0.000");
    private static final Set<String> COVERED = Set.of("PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE");
    private final CscPolicy1999 policy;

    public LeaveCalculatorApiController(CscPolicy1999 policy) { this.policy = policy; }

    @PostMapping("/calculator")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> calculate(@RequestBody CalculatorRequest r) {
        if (r.asOfDate().isBefore(r.startDate())) throw new FoundationValidationException("As-of date must be on or after the service start date.");
        List<BigDecimal> amounts = List.of(r.openingVl(), r.openingSl(), r.usedVl(), r.usedSl(), r.lwopDays(), r.plannedVl(), r.plannedSl());
        if (amounts.stream().anyMatch(v -> v.signum() < 0)) throw new FoundationValidationException("Leave day values cannot be negative.");
        if (!Set.of(0, 3, 6, 12).contains(r.forecastMonths())) throw new FoundationValidationException("Forecast horizon must be 0, 3, 6, or 12 months.");
        boolean covered = COVERED.contains(r.employmentStatus());
        if (!covered && !Set.of("JOB_ORDER", "COS").contains(r.employmentStatus())) throw new FoundationValidationException("Unsupported employment arrangement.");

        List<Map<String, String>> tableRows = new ArrayList<>();
        BigDecimal monthly = policy.monthly(1), earned = ZERO, baseline = ZERO;
        int fullMonths = 0;
        if (covered) {
            YearMonth cursor = YearMonth.from(r.startDate());
            YearMonth lastMonth = YearMonth.from(r.asOfDate());
            while (!cursor.isAfter(lastMonth)) {
                LocalDate segmentStart = r.startDate().isAfter(cursor.atDay(1)) ? r.startDate() : cursor.atDay(1);
                LocalDate segmentEnd = r.asOfDate().isBefore(cursor.atEndOfMonth()) ? r.asOfDate() : cursor.atEndOfMonth();
                int days = (int) ChronoUnit.DAYS.between(segmentStart, segmentEnd) + 1;
                boolean full = segmentStart.equals(cursor.atDay(1)) && segmentEnd.equals(cursor.atEndOfMonth());
                BigDecimal credit = full ? monthly : policy.daily(days);
                if (full) fullMonths++;
                earned = earned.add(credit); baseline = baseline.add(credit);
                tableRows.add(tableRow("CSC MC No. 41, s. 1998, Rule XVI Sec. 27 service-day schedule", cursor.toString(), full ? "30 service days" : days + " service days", credit));
                cursor = cursor.plusMonths(1);
            }
            if (r.lwopDays().signum() > 0) {
                BigDecimal lwop;
                try { lwop = r.lwopDays().setScale(2, RoundingMode.UNNECESSARY); }
                catch (ArithmeticException invalid) { throw new FoundationValidationException("LWOP conversion is verified only for exact half-day rows."); }
                if (lwop.compareTo(r.lwopDays()) != 0 || lwop.compareTo(new BigDecimal("30.00")) > 0 || fullMonths == 0)
                    throw new FoundationValidationException("LWOP proration requires an exact half-day row and at least one full service month.");
                BigDecimal prorated = policy.tableIII(new BigDecimal("30.00").subtract(lwop), lwop);
                earned = earned.add(prorated.subtract(monthly));
                tableRows.add(tableRow("CSC MC No. 41, s. 1998, Rule XVI Sec. 27 LWOP schedule", "one full monthly period", lwop.toPlainString() + " LWOP days", prorated.subtract(monthly)));
            }
        }
        earned = round(earned);
        BigDecimal tardy = duration(r.tardinessHours(), r.tardinessMinutes(), "Tardiness", tableRows);
        BigDecimal undertime = duration(r.undertimeHours(), r.undertimeMinutes(), "Undertime", tableRows);
        BigDecimal vlBefore = round(r.openingVl().add(earned));
        BigDecimal slBefore = round(r.openingSl().add(earned));
        BigDecimal slCharged = r.usedSl().min(slBefore.max(ZERO));
        BigDecimal slFallback = round(r.usedSl().subtract(slCharged));
        BigDecimal vl = round(vlBefore.subtract(r.usedVl()).subtract(slFallback).subtract(tardy).subtract(undertime));
        BigDecimal sl = round(slBefore.subtract(slCharged));
        Map<String, Object> forecast = null;
        if (r.forecastMonths() > 0) {
            LocalDate target = r.asOfDate().plusMonths(r.forecastMonths());
            BigDecimal forecastEarn = covered ? round(monthly.multiply(BigDecimal.valueOf(r.forecastMonths()))) : ZERO;
            BigDecimal fv = round(vl.add(forecastEarn).subtract(r.plannedVl()));
            BigDecimal fs = round(sl.add(forecastEarn).subtract(r.plannedSl()));
            forecast = Map.of("target_date", target.toString(), "months", r.forecastMonths(), "earned_vl", wire(forecastEarn), "earned_sl", wire(forecastEarn),
                    "projected_vl", wire(fv), "projected_sl", wire(fs), "vl_breakdown", "Current: " + wire(vl) + " +Earn: " + wire(forecastEarn) + " -Plan: " + wire(r.plannedVl()),
                    "sl_breakdown", "Current: " + wire(sl) + " +Earn: " + wire(forecastEarn) + " -Plan: " + wire(r.plannedSl()), "warning", fv.signum() < 0 || fs.signum() < 0);
        }
        long wholeMonths = ChronoUnit.MONTHS.between(YearMonth.from(r.startDate()), YearMonth.from(r.asOfDate()));
        LocalDate anniversary = r.startDate().plusMonths(wholeMonths);
        if (anniversary.isAfter(r.asOfDate())) { wholeMonths--; anniversary = r.startDate().plusMonths(wholeMonths); }
        long residual = ChronoUnit.DAYS.between(anniversary, r.asOfDate()) + 1;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("arrangement", covered ? "Civil Service standard accrual" : "Non-covered engagement; no automatic VL/SL accrual");
        result.put("covered", covered); result.put("as_of_date", r.asOfDate().toString()); result.put("start_date", r.startDate().toString());
        result.put("service_years", wholeMonths / 12); result.put("service_months", wholeMonths % 12); result.put("residual_service_days", residual);
        result.put("opening_vl", wire(round(r.openingVl()))); result.put("opening_sl", wire(round(r.openingSl())));
        result.put("earned_vl", wire(covered ? earned : ZERO)); result.put("earned_sl", wire(covered ? earned : ZERO));
        result.put("lwop_adjustment", wire(round(earned.subtract(baseline)))); result.put("used_vl", wire(round(r.usedVl()))); result.put("used_sl", wire(round(r.usedSl())));
        result.put("sl_charged_to_sl", wire(round(slCharged))); result.put("sl_fallback_to_vl", wire(slFallback));
        result.put("tardiness_deduction_vl", wire(tardy)); result.put("undertime_deduction_vl", wire(undertime));
        result.put("vl_balance", wire(vl)); result.put("sl_balance", wire(sl)); result.put("combined_remaining", wire(round(vl.add(sl))));
        result.put("applied_rule", "CSC MC No. 41, s. 1998, Rule XVI Sec. 1 and Sec. 27; exact verified lookup rows only.");
        result.put("applied_table_rows", tableRows); result.put("lwop_assumption", "Entered LWOP is applied to one full monthly accrual period using an exact CSC half-day row.");
        result.put("ledger_breakdown", List.of(Map.of("event", "OPENING_BALANCE", "vl_delta", wire(round(r.openingVl())), "sl_delta", wire(round(r.openingSl()))),
                Map.of("event", "MONTHLY_ACCRUAL", "vl_delta", wire(covered ? round(baseline) : ZERO), "sl_delta", wire(covered ? round(baseline) : ZERO)),
                Map.of("event", "LWOP_PRORATION", "vl_delta", wire(round(earned.subtract(baseline))), "sl_delta", wire(round(earned.subtract(baseline)))),
                Map.of("event", "LEAVE_USED", "vl_delta", wire(round(r.usedVl().add(slFallback).negate())), "sl_delta", wire(round(slCharged.negate()))),
                Map.of("event", "TARDINESS_DEDUCTION", "vl_delta", wire(tardy.negate()), "sl_delta", wire(ZERO)),
                Map.of("event", "UNDERTIME_DEDUCTION", "vl_delta", wire(undertime.negate()), "sl_delta", wire(ZERO))));
        result.put("forecast", forecast); return result;
    }

    private BigDecimal duration(int hours, int minutes, String label, List<Map<String, String>> rows) {
        if (hours < 0 || hours > 8 || minutes < 0 || minutes > 60 || hours == 8 && minutes > 0)
            throw new FoundationValidationException("Duration must be between zero and eight hours.");
        BigDecimal total = ZERO;
        if (hours > 0) { BigDecimal value = policy.timeUnits(hours * 60); total = total.add(value); rows.add(tableRow("CSC MC No. 41, s. 1998, Table II hours/minutes conversion", label, hours + " hours", value)); }
        if (minutes > 0) { BigDecimal value = policy.timeUnits(minutes); total = total.add(value); rows.add(tableRow("CSC MC No. 41, s. 1998, Table II hours/minutes conversion", label, minutes + " minutes", value)); }
        return round(total);
    }
    private static Map<String, String> tableRow(String table, String period, String row, BigDecimal credit) {
        return Map.of("table", table, "period", period, "row", row, "credit", wire(credit));
    }
    private static BigDecimal round(BigDecimal value) { return value.setScale(3, RoundingMode.HALF_UP); }
    private static String wire(BigDecimal value) { return round(value).toPlainString(); }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CalculatorRequest(String employmentStatus, LocalDate startDate, LocalDate asOfDate,
            BigDecimal openingVl, BigDecimal openingSl, BigDecimal usedVl, BigDecimal usedSl, BigDecimal lwopDays,
            int tardinessHours, int tardinessMinutes, int undertimeHours, int undertimeMinutes, int forecastMonths,
            BigDecimal plannedVl, BigDecimal plannedSl) {
        public CalculatorRequest {
            if (employmentStatus == null || startDate == null || asOfDate == null) throw new FoundationValidationException("Employment status and dates are required.");
            openingVl = defaultZero(openingVl); openingSl = defaultZero(openingSl); usedVl = defaultZero(usedVl); usedSl = defaultZero(usedSl);
            lwopDays = defaultZero(lwopDays); plannedVl = defaultZero(plannedVl); plannedSl = defaultZero(plannedSl);
        }
        private static BigDecimal defaultZero(BigDecimal value) { return value == null ? ZERO : value; }
    }
}
