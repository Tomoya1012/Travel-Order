from enum import StrEnum

from fastapi import Depends, HTTPException, Request, status
from sqlalchemy.orm import Session

from app.core.security import decode_access_token
from app.db.session import get_db
from app.models import User


class Role(StrEnum):
    EMPLOYEE = "EMPLOYEE"
    DEPT_HEAD = "DEPT_HEAD"
    HR_STAFF = "HR_STAFF"
    HR_ADMIN = "HR_ADMIN"
    APPROVER = "APPROVER"
    SYSTEM_ADMIN = "SYSTEM_ADMIN"


def current_user(request: Request, db: Session = Depends(get_db)) -> User:
    token = request.cookies.get("hrmis_session")
    if not token:
        auth = request.headers.get("Authorization", "")
        token = auth.removeprefix("Bearer ") if auth.startswith("Bearer ") else ""
    if not token:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Authentication required.")
    try:
        claims = decode_access_token(token)
    except Exception as exc:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid or expired session.") from exc
    user = db.get(User, claims.get("sub"))
    if not user or not user.is_active:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Account is inactive.")
    return user


def require_roles(*allowed: Role):
    def dependency(user: User = Depends(current_user)) -> User:
        if Role(user.role) not in allowed:
            raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="You do not have permission for this action.")
        return user
    return dependency
