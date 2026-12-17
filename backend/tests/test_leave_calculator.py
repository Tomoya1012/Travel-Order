from datetime import date
from decimal import Decimal

import pytest

from app.services.leave_calculator import calculate_leave_credits
from app.services.policy_data import HOUR_EQUIVALENTS, LWOP_MONTHLY_CREDIT_ROWS, MINUTE_EQUIVALENTS, SERVICE_DAY_ROWS


def tables():
    return (
        {day: Decimal(value) for day, value in enumerate(SERVICE_DAY_ROWS, 1)},
        {Decimal(step) / Decimal("2"): Decimal(value) for step, value in enumerate(LWOP_MONTHLY_CREDIT_ROWS)},
        {hours: Decimal(value) for hours, value in enumerate(HOUR_EQUIVALENTS, 1)},
        {minutes: Decimal(value) for minutes, value in enumerate(MINUTE_EQUIVALENTS, 1)},
    )


def calculate(**overrides):
    daily, lwop, hours, minutes = tables()
    values = {
        "employment_status": "PERMANENT", "start_date": date(2026, 1, 1), "as_of_date": date(2026, 3, 31),
        "opening_vl": Decimal("0.000"), "opening_sl": Decimal("0.000"),
        "used_vl": Decimal("0.000"), "used_sl": Decimal("0.000"), "lwop_days": Decimal("0.000"),
        "tardiness_hours": 0, "tardiness_minutes": 0, "undertime_hours": 0, "undertime_minutes": 0,
        "forecast_months": 0, "planned_vl": Decimal("0.000"), "planned_sl": Decimal("0.000"),
        "daily_table": daily, "lwop_table": lwop, "hours_table": hours, "minutes_table": minutes,
    }
    values.update(overrides)
    return calculate_leave_credits(**values)


def test_three_full_calendar_months_earn_exact_vl_and_sl_credits():
    result = calculate()
    assert result["earned_vl"] == Decimal("3.750")
    assert result["earned_sl"] == Decimal("3.750")
    assert result["combined_remaining"] == Decimal("7.500")


def test_partial_service_uses_exact_csc_day_row():
    result = calculate(start_date=date(2026, 1, 1), as_of_date=date(2026, 1, 24))
    assert result["earned_vl"] == Decimal("1.000")


def test_job_order_and_cos_have_no_automatic_vl_or_sl_accrual():
    for status in ("JOB_ORDER", "COS"):
        result = calculate(employment_status=status, opening_vl=Decimal("2.000"), opening_sl=Decimal("1.000"))
        assert result["earned_vl"] == Decimal("0.000")
        assert result["vl_balance"] == Decimal("2.000")
        assert not result["covered"]


def test_exhausted_sick_leave_uses_vacation_leave_but_not_vice_versa():
    sick_fallback = calculate(employment_status="COS", opening_vl=Decimal("2.000"), opening_sl=Decimal("0.500"), used_sl=Decimal("1.000"))
    assert sick_fallback["sl_charged_to_sl"] == Decimal("0.500")
    assert sick_fallback["sl_fallback_to_vl"] == Decimal("0.500")
    assert sick_fallback["vl_balance"] == Decimal("1.500")
    vacation_overdraw = calculate(employment_status="COS", opening_vl=Decimal("0.500"), opening_sl=Decimal("3.000"), used_vl=Decimal("1.000"))
    assert vacation_overdraw["vl_balance"] == Decimal("-0.500")
    assert vacation_overdraw["sl_balance"] == Decimal("3.000")


def test_tardiness_and_undertime_use_csc_hour_and_minute_rows():
    result = calculate(start_date=date(2026, 1, 1), as_of_date=date(2026, 1, 31), opening_vl=Decimal("1.000"), tardiness_minutes=60, undertime_hours=1)
    assert result["tardiness_deduction_vl"] == Decimal("0.125")
    assert result["undertime_deduction_vl"] == Decimal("0.125")
    assert result["vl_balance"] == Decimal("1.875")
    assert {row["row"] for row in result["applied_table_rows"] if "Table II" in row["table"]} == {"60 minutes", "1 hours"}


def test_monthly_lwop_requires_an_exact_table_row():
    result = calculate(start_date=date(2026, 1, 1), as_of_date=date(2026, 1, 31), lwop_days=Decimal("0.500"))
    assert result["earned_vl"] == Decimal("1.229")
    assert result["lwop_adjustment"] == Decimal("-0.021")
    assert any(row["row"] == "0.50 LWOP days / 29.50 present days" and row["credit"] == "1.229" for row in result["applied_table_rows"])
    monthly = next(row for row in result["ledger_breakdown"] if row["event"] == "MONTHLY_ACCRUAL")
    proration = next(row for row in result["ledger_breakdown"] if row["event"] == "LWOP_PRORATION")
    assert monthly["vl_delta"] + proration["vl_delta"] == Decimal("1.229")
    with pytest.raises(LookupError, match="exact half-day"):
        calculate(start_date=date(2026, 1, 1), as_of_date=date(2026, 1, 31), lwop_days=Decimal("0.250"))


def test_forecast_horizon_and_negative_warning_are_reported():
    result = calculate(
        start_date=date(2026, 1, 1), as_of_date=date(2026, 1, 31), opening_vl=Decimal("0.500"),
        forecast_months=3, planned_vl=Decimal("5.000"), planned_sl=Decimal("0.000"),
    )
    assert result["forecast"]["target_date"] == "2026-04-30"
    assert result["forecast"]["projected_vl"] == Decimal("-0.750")
    assert result["forecast"]["warning"] is True


def test_rounding_is_always_to_three_decimal_places():
    result = calculate(employment_status="COS", opening_vl=Decimal("0.000"), opening_sl=Decimal("0.000"), used_vl=Decimal("0.001"))
    assert result["vl_balance"] == Decimal("-0.001")
    assert result["vl_balance"].as_tuple().exponent == -3


def test_published_seed_rows_match_required_boundaries_and_have_no_gaps():
    daily, lwop, hours, minutes = tables()
    assert len(daily) == 30 and daily[30] == Decimal("1.250")
    assert len(lwop) == 61 and lwop[Decimal("0.00")] == Decimal("1.250")
    assert lwop[Decimal("30.00")] == Decimal("0.000")
    assert len(hours) == 8 and hours[8] == Decimal("1.000")
    assert len(minutes) == 60 and minutes[60] == Decimal("0.125")
