from pydantic import Field

from app.schemas.common import StrictModel


class DepartmentCreate(StrictModel):
    code: str = Field(min_length=1, max_length=32)
    name: str = Field(min_length=1, max_length=160)
    head_employee_id: str | None = None


class DepartmentOut(StrictModel):
    id: str
    code: str
    name: str
    head_employee_id: str | None
    is_active: bool
