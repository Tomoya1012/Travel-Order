from app.core.config import settings
from app.core.security import hash_password
from app.db.session import SessionLocal
from app.models import User
from app.services.policy_data import seed_leave_types, seed_lookup_tables


def main() -> None:
    with SessionLocal.begin() as session:
        seed_lookup_tables(session)
        seed_leave_types(session)
        if settings.seed_admin_username and settings.seed_admin_email and settings.seed_admin_password:
            existing = session.query(User).filter(User.username == settings.seed_admin_username).first()
            if not existing:
                session.add(User(username=settings.seed_admin_username, email=settings.seed_admin_email, password_hash=hash_password(settings.seed_admin_password), role="SYSTEM_ADMIN", is_active=True))


if __name__ == "__main__":
    main()
