from pydantic import Field

from app.schemas.common import StrictModel


class UserCreate(StrictModel):
    username: str = Field(min_length=1, max_length=80)
    email: str = Field(min_length=3, max_length=254)
    password: str = Field(min_length=12, max_length=256)
    employee_id: str | None = None
    role: str = Field(pattern="^(EMPLOYEE|DEPT_HEAD|HR_STAFF|HR_ADMIN|APPROVER|SYSTEM_ADMIN)$")
