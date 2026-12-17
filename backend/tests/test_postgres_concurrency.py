import os
from concurrent.futures import ThreadPoolExecutor
from datetime import date
from decimal import Decimal
from threading import Barrier

import pytest
from fastapi import HTTPException
from sqlalchemy import select
from sqlalchemy.orm import sessionmaker

from app.models import Employee, LeaveLedger, User
from app.schemas.leave import LeaveApplicationCreate
from app.services.leave_service import create_application, transition_application

pytestmark = pytest.mark.skipif(not os.getenv("TEST_DATABASE_URL", "").startswith("postgresql"), reason="Set TEST_DATABASE_URL to a dedicated PostgreSQL 16 test database to run row-lock concurrency coverage.")


def test_concurrent_leave_submissions_cannot_double_book_one_balance(engine):
    factory = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)
    with factory.begin() as session:
        employee = session.scalar(select(Employee).where(Employee.employee_no == "EMP-002"))
        applicant = session.scalar(select(User).where(User.username == "applicant"))
        applicant_id = applicant.id
        employee_id = employee.id
        session.add(LeaveLedger(employee_id=employee_id, effective_date=date(2026, 1, 1), event_type="OPENING_BALANCE", vl_delta=Decimal("1.000"), sl_delta=Decimal("0.000"), other_delta=Decimal("0.000")))

    barrier = Barrier(2)

    def submit_one():
        with factory() as session:
            actor = session.get(User, applicant_id)
            application = create_application(session, actor, LeaveApplicationCreate(leave_type_code="VL", start_date=date(2026, 12, 20), end_date=date(2026, 12, 20), working_days=Decimal("0.600")))
            session.commit()
            application_id = application.id
            barrier.wait(timeout=10)
            try:
                transition_application(session, application_id, "submit", actor)
                session.commit()
                return "submitted"
            except HTTPException as exc:
                session.rollback()
                return f"rejected-{exc.status_code}"

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(lambda _: submit_one(), range(2)))
    assert sorted(results) == ["rejected-409", "submitted"]
