from datetime import date

from pydantic import Field

from app.schemas.common import StrictModel


class EmployeeCreate(StrictModel):
    employee_no: str = Field(min_length=1, max_length=40)
    full_name: str = Field(min_length=1, max_length=200)
    department_id: str | None = None
    position_title: str = Field(default="", max_length=160)
    salary_grade: int | None = Field(default=None, ge=1, le=40)
    employment_status: str = Field(pattern="^(PERMANENT|TEMPORARY|COTERMINOUS|FIXED_TERM|CONTRACTUAL|CASUAL|SUBSTITUTE|JOB_ORDER|COS)$")
    date_hired: date
    separation_date: date | None = None
    biometric_user_id: str | None = Field(default=None, max_length=80)
    explicit_leave_rule: str | None = Field(default=None, max_length=300)


class EmployeeOut(StrictModel):
    id: str
    employee_no: str
    full_name: str
    department_id: str | None
    position_title: str
    salary_grade: int | None
    employment_status: str
    date_hired: date
    separation_date: date | None
    biometric_user_id: str | None
    is_active: bool
    explicit_leave_rule: str | None = None
