from decimal import Decimal

# Values transcribed from the CSC MC No. 41, s. 1998 official PDF.
# Rule XVI, Sec. 27 prints the 1..30 service-day and 0..30 LWOP schedules.
# The circular labels its hours/minutes conversion "Table II"; the prompt's
# table numbering differs. Only printed rows are seeded; no interpolation is used.
CSC_SOURCE = "CSC MC No. 41, s. 1998, official CSC PDF, Rule XVI Sec. 27 / Table II"

SERVICE_DAY_ROWS = (
    "0.042", "0.083", "0.125", "0.167", "0.208", "0.250", "0.292", "0.333", "0.375", "0.417",
    "0.458", "0.500", "0.542", "0.583", "0.625", "0.667", "0.708", "0.750", "0.792", "0.833",
    "0.875", "0.917", "0.958", "1.000", "1.042", "1.083", "1.125", "1.167", "1.208", "1.250",
)

LWOP_MONTHLY_CREDIT_ROWS = (
    "1.250", "1.229", "1.208", "1.188", "1.167", "1.146", "1.125", "1.104", "1.083", "1.063",
    "1.042", "1.021", "1.000", "0.979", "0.958", "0.938", "0.917", "0.896", "0.875", "0.854",
    "0.833", "0.813", "0.792", "0.771", "0.750", "0.729", "0.708", "0.687", "0.667", "0.646",
    "0.625", "0.604", "0.583", "0.562", "0.542", "0.521", "0.500", "0.479", "0.458", "0.437",
    "0.417", "0.396", "0.375", "0.354", "0.333", "0.312", "0.292", "0.271", "0.250", "0.229",
    "0.208", "0.187", "0.167", "0.146", "0.125", "0.104", "0.083", "0.062", "0.042", "0.021",
    "0.000",
)

MINUTE_EQUIVALENTS = (
    "0.002", "0.004", "0.006", "0.008", "0.010", "0.012", "0.015", "0.017", "0.019", "0.021",
    "0.023", "0.025", "0.027", "0.029", "0.031", "0.033", "0.035", "0.037", "0.040", "0.042",
    "0.044", "0.046", "0.048", "0.050", "0.052", "0.054", "0.056", "0.058", "0.060", "0.062",
    "0.065", "0.067", "0.069", "0.071", "0.073", "0.075", "0.077", "0.079", "0.081", "0.083",
    "0.085", "0.087", "0.090", "0.092", "0.094", "0.096", "0.098", "0.100", "0.102", "0.104",
    "0.106", "0.108", "0.110", "0.112", "0.115", "0.117", "0.119", "0.121", "0.123", "0.125",
)

HOUR_EQUIVALENTS = ("0.125", "0.250", "0.375", "0.500", "0.625", "0.750", "0.875", "1.000")


def seed_lookup_tables(session) -> None:
    from app.models import AccrualDaily, LeaveAccrualLwop, UndertimeConversion

    for day, credit in enumerate(SERVICE_DAY_ROWS, start=1):
        if session.get(AccrualDaily, day) is None:
            session.add(AccrualDaily(service_days=day, earned_credit=Decimal(credit), is_verified=True, source_note=CSC_SOURCE))
    for half_day_step, credit in enumerate(LWOP_MONTHLY_CREDIT_ROWS):
        lwop_days = Decimal(half_day_step) / Decimal("2")
        if session.get(LeaveAccrualLwop, lwop_days) is None:
            session.add(LeaveAccrualLwop(lwop_days=lwop_days, present_days=Decimal("30.00") - lwop_days, monthly_credit=Decimal(credit), is_verified=True, source_note=CSC_SOURCE))
    for quantity, equivalent in enumerate(HOUR_EQUIVALENTS, start=1):
        if session.get(UndertimeConversion, ("HOURS", quantity)) is None:
            session.add(UndertimeConversion(unit="HOURS", quantity=quantity, equivalent_day=Decimal(equivalent), is_verified=True, source_note=CSC_SOURCE))
    for quantity, equivalent in enumerate(MINUTE_EQUIVALENTS, start=1):
        if session.get(UndertimeConversion, ("MINUTES", quantity)) is None:
            session.add(UndertimeConversion(unit="MINUTES", quantity=quantity, equivalent_day=Decimal(equivalent), is_verified=True, source_note=CSC_SOURCE))


LEAVE_TYPE_ROWS = (
    {"code": "VL", "name": "Vacation Leave", "description": "Cumulative vacation leave credits.", "annual_limit": None, "cumulative": True, "deduction_pool": "VL", "eligibility_statuses": ["PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE"], "attachment_required": False, "confidential_remarks": False, "max_consecutive_days": None, "available_from_assumption": False},
    {"code": "SL", "name": "Sick Leave", "description": "Cumulative sick leave credits; exhausted SL may be followed by VL.", "annual_limit": None, "cumulative": True, "deduction_pool": "SL", "eligibility_statuses": ["PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE"], "attachment_required": False, "confidential_remarks": True, "max_consecutive_days": None, "available_from_assumption": False},
    {"code": "FL", "name": "Mandatory / Forced Leave", "description": "Five working days annually when VL is at least 10.000; unused allowance is forfeited at year end.", "annual_limit": Decimal("5.000"), "cumulative": False, "deduction_pool": "VL", "eligibility_statuses": ["PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE"], "attachment_required": False, "confidential_remarks": False, "max_consecutive_days": None, "available_from_assumption": False, "rule_options": {"forfeit_at_year_end": True, "minimum_posted_vl": "10.000"}},
    {"code": "SPL", "name": "Special Leave Privilege", "description": "Up to three days per calendar year; non-cumulative.", "annual_limit": Decimal("3.000"), "cumulative": False, "deduction_pool": "OTHER", "eligibility_statuses": ["PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE"], "attachment_required": False, "confidential_remarks": False, "max_consecutive_days": None, "available_from_assumption": False},
    {"code": "ML", "name": "Maternity Leave", "description": "Maternity leave under applicable law; optional solo parent and allocation entitlements require HR verification.", "annual_limit": Decimal("105.000"), "cumulative": False, "deduction_pool": "OTHER", "eligibility_statuses": ["PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE"], "attachment_required": True, "confidential_remarks": True, "max_consecutive_days": None, "available_from_assumption": False, "rule_options": {"solo_parent_extension_days": "15.000", "childcare_allocation_per_cs_form_6a_days": "7.000"}},
    {"code": "PL", "name": "Paternity Leave", "description": "Seven days per qualifying event, subject to HR verification.", "annual_limit": Decimal("7.000"), "cumulative": False, "deduction_pool": "OTHER", "eligibility_statuses": ["PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE"], "attachment_required": True, "confidential_remarks": False, "max_consecutive_days": None, "available_from_assumption": False},
    {"code": "WL", "name": "Wellness Leave", "description": "CSC MC No. 01, s. 2026: up to five days per year; separate, non-cumulative, and confidential.", "annual_limit": Decimal("5.000"), "cumulative": False, "deduction_pool": "OTHER", "eligibility_statuses": ["PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE"], "attachment_required": False, "confidential_remarks": True, "max_consecutive_days": Decimal("3.000"), "available_from_assumption": True, "rule_options": {"effective_from": "2026-01-01", "non_cumulative": True, "forfeit_at_year_end": True, "filing_notice_days": 5, "jo_cos_subject_to_contract": True}},
)


def seed_leave_types(session) -> None:
    from app.models import LeaveType

    for row in LEAVE_TYPE_ROWS:
        if session.get(LeaveType, row["code"]) is None:
            session.add(LeaveType(**(row | {"rule_options": row.get("rule_options", {})}), is_active=True))
