from datetime import date
import os

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

from app.core.config import settings
from app.core.security import hash_password
from app.db.base import Base
from app.db.session import get_db
from app.main import app
from app.models import Department, Employee, User
from app.services.policy_data import seed_leave_types, seed_lookup_tables


@pytest.fixture
def engine(monkeypatch):
    monkeypatch.setattr(settings, "jwt_secret", "test-secret-key-that-is-at-least-32-chars")
    monkeypatch.setattr(settings, "mayor_name", "Test Mayor")
    monkeypatch.setattr(settings, "vice_mayor_name", "Test Vice Mayor")
    test_url = os.getenv("TEST_DATABASE_URL", "sqlite+pysqlite://")
    if test_url.startswith("sqlite"):
        database_engine = create_engine(test_url, connect_args={"check_same_thread": False}, poolclass=StaticPool)
    else:
        database_engine = create_engine(test_url, pool_pre_ping=True)
    Base.metadata.create_all(database_engine)
    factory = sessionmaker(bind=database_engine, autoflush=False, expire_on_commit=False)
    with factory.begin() as session:
        seed_lookup_tables(session)
        seed_leave_types(session)
        department = Department(code="ADM", name="Administration")
        session.add(department)
        session.flush()
        head = Employee(employee_no="EMP-001", full_name="Test Department Head", department_id=department.id, position_title="Department Head", employment_status="PERMANENT", date_hired=date(2020, 1, 1), is_active=True)
        applicant = Employee(employee_no="EMP-002", full_name="Test Applicant", department_id=department.id, position_title="Clerk", employment_status="PERMANENT", date_hired=date(2020, 1, 1), is_active=True)
        session.add_all([head, applicant])
        session.flush()
        department.head_employee_id = head.id
        session.add_all([
            User(username="depthead", email="head@example.test", password_hash=hash_password("correct-horse-battery-staple"), employee_id=head.id, role="DEPT_HEAD", is_active=True),
            User(username="applicant", email="applicant@example.test", password_hash=hash_password("correct-horse-battery-staple"), employee_id=applicant.id, role="EMPLOYEE", is_active=True),
            User(username="hradmin", email="hr@example.test", password_hash=hash_password("correct-horse-battery-staple"), role="HR_ADMIN", is_active=True),
            User(username="hrstaff", email="staff@example.test", password_hash=hash_password("correct-horse-battery-staple"), role="HR_STAFF", is_active=True),
            User(username="approver", email="approver@example.test", password_hash=hash_password("correct-horse-battery-staple"), role="APPROVER", is_active=True),
        ])
    yield database_engine
    app.dependency_overrides.clear()
    Base.metadata.drop_all(database_engine)
    database_engine.dispose()


@pytest.fixture
def db(engine):
    factory = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)
    session = factory()
    yield session
    session.close()


@pytest.fixture
def client(engine):
    factory = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)

    def override_get_db():
        session = factory()
        try:
            yield session
        finally:
            session.close()

    app.dependency_overrides[get_db] = override_get_db
    with TestClient(app) as test_client:
        yield test_client
    app.dependency_overrides.clear()


def login(client: TestClient, username: str = "applicant") -> None:
    response = client.post("/api/v1/auth/login", json={"username": username, "password": "correct-horse-battery-staple"})
    assert response.status_code == 200, response.text
