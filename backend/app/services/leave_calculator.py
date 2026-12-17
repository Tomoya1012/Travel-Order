from calendar import monthrange
from datetime import date
from decimal import Decimal, ROUND_HALF_UP

ZERO = Decimal("0.000")
QUANTUM = Decimal("0.001")
COVERED_STATUSES = {"PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE"}


def round_days(value: Decimal) -> Decimal:
    return value.quantize(QUANTUM, rounding=ROUND_HALF_UP)


def _month_segments(start: date, end: date):
    cursor = date(start.year, start.month, 1)
    while cursor <= end:
        last = date(cursor.year, cursor.month, monthrange(cursor.year, cursor.month)[1])
        segment_start = max(start, cursor)
        segment_end = min(end, last)
        if segment_start <= segment_end:
            yield cursor, segment_start, segment_end, last
        if cursor.month == 12:
            cursor = date(cursor.year + 1, 1, 1)
        else:
            cursor = date(cursor.year, cursor.month + 1, 1)


def _service_months(start: date, end: date) -> tuple[int, int]:
    months = (end.year - start.year) * 12 + end.month - start.month
    if end.day < start.day:
        months -= 1
    months = max(months, 0)
    remainder_start_month = (start.year * 12 + start.month - 1 + months) % 12 + 1
    remainder_start_year = (start.year * 12 + start.month - 1 + months) // 12
    try:
        anniversary = date(remainder_start_year, remainder_start_month, start.day)
    except ValueError:
        anniversary = date(remainder_start_year, remainder_start_month, monthrange(remainder_start_year, remainder_start_month)[1])
    residual_days = max(0, (end - anniversary).days + 1)
    return months, residual_days


def _duration_days(
    hours: int,
    minutes: int,
    hours_table: dict[int, Decimal],
    minutes_table: dict[int, Decimal],
    applied_rows: list[dict[str, str]],
    label: str,
) -> Decimal:
    if hours < 0 or hours > 8 or minutes < 0 or minutes > 60 or (hours == 8 and minutes > 0):
        raise ValueError("Duration must be between zero and eight hours.")
    result = ZERO
    if hours:
        if hours not in hours_table:
            raise LookupError(f"No verified CSC hours conversion exists for {hours} hours.")
        equivalent = hours_table[hours]
        result += equivalent
        applied_rows.append({
            "table": "CSC MC No. 41, s. 1998, Table II hours/minutes conversion",
            "period": label,
            "row": f"{hours} hours",
            "credit": f"{equivalent:.3f}",
        })
    if minutes:
        if minutes not in minutes_table:
            raise LookupError(f"No verified CSC minutes conversion exists for {minutes} minutes.")
        equivalent = minutes_table[minutes]
        result += equivalent
        applied_rows.append({
            "table": "CSC MC No. 41, s. 1998, Table II hours/minutes conversion",
            "period": label,
            "row": f"{minutes} minutes",
            "credit": f"{equivalent:.3f}",
        })
    return round_days(result)


def calculate_leave_credits(
    *, employment_status: str, start_date: date, as_of_date: date,
    opening_vl: Decimal, opening_sl: Decimal, used_vl: Decimal, used_sl: Decimal,
    lwop_days: Decimal, tardiness_hours: int, tardiness_minutes: int,
    undertime_hours: int, undertime_minutes: int, forecast_months: int,
    planned_vl: Decimal, planned_sl: Decimal,
    daily_table: dict[int, Decimal], lwop_table: dict[Decimal, Decimal],
    hours_table: dict[int, Decimal], minutes_table: dict[int, Decimal],
) -> dict:
    if as_of_date < start_date:
        raise ValueError("As-of date must be on or after the service start date.")
    values = (opening_vl, opening_sl, used_vl, used_sl, lwop_days, planned_vl, planned_sl)
    if any(value < 0 for value in values):
        raise ValueError("Leave day values cannot be negative.")
    if forecast_months not in (0, 3, 6, 12):
        raise ValueError("Forecast horizon must be 0, 3, 6, or 12 months.")

    covered = employment_status in COVERED_STATUSES
    segments = list(_month_segments(start_date, as_of_date))
    monthly_credit = daily_table.get(30)
    if covered and forecast_months and monthly_credit is None:
        raise LookupError("No verified CSC monthly accrual row exists for 30 service days.")
    earned = ZERO
    baseline_earned = ZERO
    full_month_count = 0
    applied_table_rows: list[dict[str, str]] = []
    if covered:
        for month, segment_start, segment_end, last in segments:
            if segment_start.day == 1 and segment_end == last:
                if monthly_credit is None:
                    raise LookupError("No verified CSC monthly accrual row exists for 30 service days.")
                segment_credit = monthly_credit
                full_month_count += 1
                row_description = "30 service days"
            else:
                service_days = (segment_end - segment_start).days + 1
                if service_days > 30 or service_days not in daily_table:
                    raise LookupError(f"No verified CSC service-day conversion exists for {service_days} days.")
                segment_credit = daily_table[service_days]
                row_description = f"{service_days} service days"
            earned += segment_credit
            baseline_earned += segment_credit
            applied_table_rows.append({
                "table": "CSC MC No. 41, s. 1998, Rule XVI Sec. 27 service-day schedule",
                "period": month.strftime("%Y-%m"),
                "row": row_description,
                "credit": f"{segment_credit:.3f}",
            })
        if lwop_days:
            key = lwop_days.quantize(Decimal("0.01"))
            if key != lwop_days or key not in lwop_table:
                raise LookupError("LWOP conversion is verified only for the exact half-day rows in the CSC schedule.")
            if key > Decimal("30.00") or not full_month_count:
                raise ValueError("Monthly LWOP proration requires at least one full service month and no more than 30 days.")
            if monthly_credit is None:
                raise LookupError("No verified CSC monthly accrual row exists for 30 service days.")
            lwop_credit = lwop_table[key]
            earned += lwop_credit - monthly_credit
            applied_table_rows.append({
                "table": "CSC MC No. 41, s. 1998, Rule XVI Sec. 27 LWOP schedule",
                "period": "one full monthly period (entered assumption)",
                "row": f"{key:.2f} LWOP days / {Decimal('30.00') - key:.2f} present days",
                "credit": f"{lwop_credit:.3f}",
            })
    else:
        earned = ZERO

    earned = round_days(earned)
    if employment_status not in COVERED_STATUSES and employment_status not in {"JOB_ORDER", "COS"}:
        raise ValueError("Unsupported employment arrangement.")
    tardiness = _duration_days(tardiness_hours, tardiness_minutes, hours_table, minutes_table, applied_table_rows, "Tardiness")
    undertime = _duration_days(undertime_hours, undertime_minutes, hours_table, minutes_table, applied_table_rows, "Undertime")
    vl_before_usage = round_days(opening_vl + earned)
    sl_before_usage = round_days(opening_sl + earned)
    sl_charged = min(used_sl, max(sl_before_usage, ZERO))
    sl_to_vl = round_days(used_sl - sl_charged)
    remaining_sl = round_days(sl_before_usage - sl_charged)
    remaining_vl = round_days(vl_before_usage - used_vl - sl_to_vl - tardiness - undertime)
    earned_per_pool = earned if covered else ZERO

    forecast = None
    if forecast_months:
        target = _add_months(as_of_date, forecast_months)
        forecast_earn = round_days(monthly_credit * forecast_months) if covered and monthly_credit is not None else ZERO
        forecast_vl = round_days(remaining_vl + forecast_earn - planned_vl)
        forecast_sl = round_days(remaining_sl + forecast_earn - planned_sl)
        forecast = {
            "target_date": target.isoformat(),
            "months": forecast_months,
            "earned_vl": forecast_earn,
            "earned_sl": forecast_earn,
            "projected_vl": forecast_vl,
            "projected_sl": forecast_sl,
            "vl_breakdown": f"Current: {remaining_vl:.3f} • +Earn: {forecast_earn:.3f} • −Plan: {planned_vl:.3f}",
            "sl_breakdown": f"Current: {remaining_sl:.3f} • +Earn: {forecast_earn:.3f} • −Plan: {planned_sl:.3f}",
            "warning": forecast_vl < 0 or forecast_sl < 0,
        }
    completed_months, residual_days = _service_months(start_date, as_of_date)
    return {
        "arrangement": "Civil Service standard accrual" if covered else "Non-covered engagement; no automatic VL/SL accrual",
        "covered": covered,
        "as_of_date": as_of_date.isoformat(),
        "start_date": start_date.isoformat(),
        "service_years": completed_months // 12,
        "service_months": completed_months % 12,
        "residual_service_days": residual_days,
        "opening_vl": round_days(opening_vl),
        "opening_sl": round_days(opening_sl),
        "earned_vl": earned_per_pool,
        "earned_sl": earned_per_pool,
        "lwop_adjustment": round_days(earned - baseline_earned),
        "used_vl": round_days(used_vl),
        "used_sl": round_days(used_sl),
        "sl_charged_to_sl": round_days(sl_charged),
        "sl_fallback_to_vl": sl_to_vl,
        "tardiness_deduction_vl": tardiness,
        "undertime_deduction_vl": undertime,
        "vl_balance": remaining_vl,
        "sl_balance": remaining_sl,
        "combined_remaining": round_days(remaining_vl + remaining_sl),
        "ledger_breakdown": [
            {"event": "OPENING_BALANCE", "vl_delta": round_days(opening_vl), "sl_delta": round_days(opening_sl)},
            {"event": "MONTHLY_ACCRUAL", "vl_delta": round_days(baseline_earned if covered else ZERO), "sl_delta": round_days(baseline_earned if covered else ZERO)},
            {"event": "LWOP_PRORATION", "vl_delta": round_days(earned - baseline_earned), "sl_delta": round_days(earned - baseline_earned)},
            {"event": "LEAVE_USED", "vl_delta": -round_days(used_vl + sl_to_vl), "sl_delta": -round_days(sl_charged)},
            {"event": "TARDINESS_DEDUCTION", "vl_delta": -tardiness, "sl_delta": ZERO},
            {"event": "UNDERTIME_DEDUCTION", "vl_delta": -undertime, "sl_delta": ZERO},
        ],
        "applied_rule": "CSC MC No. 41, s. 1998, Rule XVI Sec. 1 and Sec. 27; exact verified lookup rows only.",
        "applied_table_rows": applied_table_rows,
        "lwop_assumption": "Entered LWOP is applied to one full monthly accrual period using an exact CSC half-day row; use a certified opening balance for historical periods with distributed LWOP.",
        "forecast": forecast,
    }


def _add_months(value: date, months: int) -> date:
    absolute = value.year * 12 + value.month - 1 + months
    year, month_index = divmod(absolute, 12)
    month = month_index + 1
    return date(year, month, min(value.day, monthrange(year, month)[1]))
