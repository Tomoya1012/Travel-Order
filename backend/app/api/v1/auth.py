from fastapi import APIRouter, Depends, HTTPException, Response, status
from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from app.core.config import settings
from app.core.roles import current_user
from app.core.security import create_access_token, verify_password
from app.db.session import get_db
from app.models import User
from app.schemas.auth import LoginRequest, UserOut

router = APIRouter(prefix="/auth", tags=["auth"])


@router.post("/login", response_model=UserOut)
def login(payload: LoginRequest, response: Response, db: Session = Depends(get_db)):
    if len(settings.jwt_secret) < 32:
        raise HTTPException(503, "Backend JWT secret is not configured.")
    user = db.scalar(select(User).where(or_(User.username == payload.username, User.email == payload.username)))
    if not user or not user.is_active or not verify_password(payload.password, user.password_hash):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid username or password.")
    token = create_access_token(user.id, user.role)
    response.set_cookie("hrmis_session", token, httponly=True, secure=settings.cookie_secure, samesite="strict", max_age=settings.jwt_expire_minutes * 60, path="/api/v1")
    return UserOut(id=user.id, username=user.username, email=user.email, employee_id=user.employee_id, role=user.role)


@router.post("/logout", status_code=204)
def logout(response: Response):
    response.delete_cookie("hrmis_session", path="/api/v1", httponly=True, secure=settings.cookie_secure, samesite="strict")


@router.get("/me", response_model=UserOut)
def me(user: User = Depends(current_user)):
    return UserOut(id=user.id, username=user.username, email=user.email, employee_id=user.employee_id, role=user.role)
