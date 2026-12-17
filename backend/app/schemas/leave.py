from datetime import date
from decimal import Decimal
from typing import Literal

from pydantic import Field, field_validator, model_validator

from app.schemas.common import NonNegativeDays, StrictModel


class CalculatorRequest(StrictModel):
    employment_status: str = Field(pattern="^(PERMANENT|TEMPORARY|COTERMINOUS|FIXED_TERM|CONTRACTUAL|CASUAL|SUBSTITUTE|JOB_ORDER|COS)$")
    start_date: date
    as_of_date: date
    opening_vl: NonNegativeDays = Decimal("0.000")
    opening_sl: NonNegativeDays = Decimal("0.000")
    used_vl: NonNegativeDays = Decimal("0.000")
    used_sl: NonNegativeDays = Decimal("0.000")
    lwop_days: NonNegativeDays = Decimal("0.000")
    tardiness_hours: int = Field(default=0, ge=0, le=8)
    tardiness_minutes: int = Field(default=0, ge=0, le=60)
    undertime_hours: int = Field(default=0, ge=0, le=8)
    undertime_minutes: int = Field(default=0, ge=0, le=60)
    forecast_months: Literal[0, 3, 6, 12] = 0
    planned_vl: NonNegativeDays = Decimal("0.000")
    planned_sl: NonNegativeDays = Decimal("0.000")

    @model_validator(mode="after")
    def validate_dates(self):
        if self.as_of_date < self.start_date:
            raise ValueError("As-of date must be on or after the service start date.")
        if (self.tardiness_hours == 8 and self.tardiness_minutes > 0) or (self.undertime_hours == 8 and self.undertime_minutes > 0):
            raise ValueError("A duration cannot exceed eight hours.")
        return self


class LeaveTypePatch(StrictModel):
    name: str | None = Field(default=None, min_length=1, max_length=100)
    description: str | None = None
    annual_limit: NonNegativeDays | None = None
    cumulative: bool | None = None
    deduction_pool: str | None = Field(default=None, pattern="^(VL|SL|OTHER|NONE)$")
    eligibility_statuses: list[str] | None = None
    attachment_required: bool | None = None
    confidential_remarks: bool | None = None
    max_consecutive_days: NonNegativeDays | None = None
    available_from_assumption: bool | None = None
    rule_options: dict | None = None

    @field_validator("eligibility_statuses")
    @classmethod
    def validate_eligibility_statuses(cls, value):
        if value is not None:
            allowed = {"PERMANENT", "TEMPORARY", "COTERMINOUS", "FIXED_TERM", "CONTRACTUAL", "CASUAL", "SUBSTITUTE", "JOB_ORDER", "COS"}
            if not set(value).issubset(allowed):
                raise ValueError("Eligibility statuses contain an unsupported employment arrangement.")
        return value


class LeaveApplicationCreate(StrictModel):
    employee_id: str | None = None
    leave_type_code: str = Field(min_length=1, max_length=12)
    start_date: date
    end_date: date
    working_days: NonNegativeDays
    purpose: str = Field(default="", max_length=4000)
    confidential_remarks: str | None = Field(default=None, max_length=4000)
    attachment_ref: str | None = Field(default=None, max_length=500)
    emergency_filing: bool = False

    @model_validator(mode="after")
    def validate_dates_and_days(self):
        if self.end_date < self.start_date:
            raise ValueError("End date must be on or after start date.")
        if self.working_days <= 0:
            raise ValueError("Working days must be greater than zero.")
        return self


class ApplicationDecision(StrictModel):
    remarks: str | None = Field(default=None, max_length=2000)


class CancellationRequest(StrictModel):
    cancellation_remarks: str = Field(min_length=1, max_length=2000)


class SigningAuthorityRequest(StrictModel):
    signatory_type: Literal["MAYOR", "VICE_MAYOR", "ACTING_MAYOR"]
    custom_name: str | None = Field(default=None, max_length=160)

    @model_validator(mode="after")
    def acting_name_required(self):
        if self.signatory_type == "ACTING_MAYOR" and not self.custom_name:
            raise ValueError("A custom name is required for an Acting Mayor.")
        return self


class ApplicationOut(StrictModel):
    id: str
    employee_id: str
    employee_name: str
    leave_type_code: str
    leave_type_name: str
    start_date: date
    end_date: date
    working_days: Decimal
    purpose: str
    confidential_remarks: str | None = None
    status: str
    document_number: str | None
    certified_balance_snapshot: dict | None
    signatory_name_snapshot: str | None
    signatory_title_snapshot: str | None
    cancellation_remarks: str | None
    created_at: str


class MonthlyEmployeeInput(StrictModel):
    employee_id: str
    lwop_days: NonNegativeDays = Decimal("0.000")
    tardiness_minutes: int = Field(default=0, ge=0)
    undertime_minutes: int = Field(default=0, ge=0)
    remarks: str | None = Field(default=None, max_length=1000)


class MonthlyBatchRequest(StrictModel):
    period_ym: str = Field(pattern="^\\d{4}-(0[1-9]|1[0-2])$")
    employees: list[MonthlyEmployeeInput] = Field(min_length=1, max_length=2000)

    @model_validator(mode="after")
    def unique_employee_rows(self):
        ids = [row.employee_id for row in self.employees]
        if len(ids) != len(set(ids)):
            raise ValueError("An employee may appear only once in a monthly batch.")
        return self


class LedgerEntryOut(StrictModel):
    id: str
    employee_id: str
    effective_date: date
    period_ym: str | None
    event_type: str
    vl_delta: Decimal
    sl_delta: Decimal
    other_delta: Decimal
    source_ref_id: str | None
    remarks: str | None
    created_at: str
