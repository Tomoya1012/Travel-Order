from pydantic import Field

from app.schemas.common import StrictModel


class LoginRequest(StrictModel):
    username: str = Field(min_length=1, max_length=80)
    password: str = Field(min_length=1, max_length=256)


class UserOut(StrictModel):
    id: str
    username: str
    email: str
    employee_id: str | None
    role: str
