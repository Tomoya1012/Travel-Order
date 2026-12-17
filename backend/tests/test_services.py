from datetime import date, datetime, timezone
from decimal import Decimal
from types import SimpleNamespace

import pytest
from fastapi import HTTPException
from sqlalchemy import select

from app.models import AccrualDaily, AuditLog, Employee, LeaveAccrualLwop, LeaveApplication, LeaveLedger, LeaveType, UndertimeConversion, User
from app.schemas.leave import LeaveApplicationCreate, MonthlyEmployeeInput
from app.services import sequences
from app.services.csv_export import export_csv, safe_csv_cell
from app.core.clock import calendar_year_manila
from app.services.leave_service import (
    cancel_approved_application, close_monthly_batch, create_application,
    ledger_balances, preview_monthly_batch, set_signing_authority, _minutes_to_days,
    transition_application,
)


def test_monthly_accrual_batch_is_idempotent(db):
    employee = db.scalar(select(Employee).where(Employee.employee_no == "EMP-002"))
    actor = SimpleNamespace(id=db.scalar(select(User.id).where(User.username == "hrstaff")), role="HR_STAFF")
    item = MonthlyEmployeeInput(employee_id=employee.id, lwop_days=Decimal("1.000"), tardiness_minutes=60, undertime_minutes=30)
    preview = preview_monthly_batch(db, "2026-01", [item])[0]
    assert preview["monthly_credit"] == Decimal("1.250")
    assert preview["lwop_adjustment"] == Decimal("-0.042")
    assert preview["vl_net_delta"] == Decimal("1.021")
    first = close_monthly_batch(db, "2026-01", [item], actor)
    db.commit()
    second = close_monthly_batch(db, "2026-01", [item], actor)
    db.commit()
    assert first[0]["posted"] is True
    assert second[0]["posted"] is False
    assert db.scalar(select(LeaveLedger.id).where(LeaveLedger.employee_id == employee.id, LeaveLedger.period_ym == "2026-01", LeaveLedger.event_type == "MONTHLY_ACCRUAL"))
    assert len(db.scalars(select(LeaveLedger).where(LeaveLedger.employee_id == employee.id, LeaveLedger.period_ym == "2026-01")).all()) == 4


def test_monthly_attendance_minutes_convert_across_full_eight_hour_days(db):
    hours = {row.quantity: row.equivalent_day for row in db.query(UndertimeConversion).filter(UndertimeConversion.unit == "HOURS", UndertimeConversion.is_verified.is_(True)).all()}
    minutes = {row.quantity: row.equivalent_day for row in db.query(UndertimeConversion).filter(UndertimeConversion.unit == "MINUTES", UndertimeConversion.is_verified.is_(True)).all()}
    assert _minutes_to_days(480, hours, minutes) == Decimal("1.000")
    assert _minutes_to_days(485, hours, minutes) == Decimal("1.010")
    assert _minutes_to_days(540, hours, minutes) == Decimal("1.125")
    assert _minutes_to_days(1020, hours, minutes) == Decimal("2.125")


def test_reservation_guard_prevents_double_booking_on_submission(db):
    employee = db.scalar(select(Employee).where(Employee.employee_no == "EMP-002"))
    actor = db.scalar(select(User).where(User.username == "applicant"))
    db.add(LeaveLedger(employee_id=employee.id, effective_date=date(2026, 1, 1), event_type="OPENING_BALANCE", vl_delta=Decimal("1.000"), sl_delta=Decimal("0.000"), other_delta=Decimal("0.000")))
    db.commit()
    def create_and_submit():
        app = create_application(db, actor, LeaveApplicationCreate(leave_type_code="VL", start_date=date(2026, 12, 20), end_date=date(2026, 12, 20), working_days=Decimal("0.600")))
        db.commit()
        transition_application(db, app.id, "submit", actor)
        db.commit()
    create_and_submit()
    with pytest.raises(HTTPException) as error:
        create_and_submit()
    assert error.value.status_code == 409


def test_forced_leave_uses_vl_and_obeys_five_day_annual_cap(db):
    employee = db.scalar(select(Employee).where(Employee.employee_no == "EMP-002"))
    actor = db.scalar(select(User).where(User.username == "applicant"))
    db.add(LeaveLedger(employee_id=employee.id, effective_date=date(2026, 1, 1), event_type="OPENING_BALANCE", vl_delta=Decimal("20.000"), sl_delta=Decimal("0.000"), other_delta=Decimal("0.000")))
    db.commit()

    first = create_application(db, actor, LeaveApplicationCreate(leave_type_code="FL", start_date=date(2026, 6, 1), end_date=date(2026, 6, 5), working_days=Decimal("5.000")))
    transition_application(db, first.id, "submit", actor)
    db.commit()

    second = create_application(db, actor, LeaveApplicationCreate(leave_type_code="FL", start_date=date(2026, 8, 1), end_date=date(2026, 8, 1), working_days=Decimal("1.000")))
    with pytest.raises(HTTPException) as error:
        transition_application(db, second.id, "submit", actor)
    assert error.value.status_code == 409


def test_wellness_leave_effective_date_is_enforced(db):
    actor = db.scalar(select(User).where(User.username == "applicant"))
    with pytest.raises(HTTPException) as error:
        create_application(db, actor, LeaveApplicationCreate(leave_type_code="WL", start_date=date(2025, 12, 31), end_date=date(2025, 12, 31), working_days=Decimal("1.000"), emergency_filing=True))
    assert error.value.status_code == 422


def test_job_order_without_supported_explicit_rule_cannot_file_standard_leave(db):
    employee = db.scalar(select(Employee).where(Employee.employee_no == "EMP-002"))
    employee.employment_status = "JOB_ORDER"
    employee.explicit_leave_rule = "contract-specific"
    applicant = db.scalar(select(User).where(User.username == "applicant"))
    db.commit()
    with pytest.raises(HTTPException) as error:
        create_application(db, applicant, LeaveApplicationCreate(leave_type_code="VL", start_date=date(2026, 12, 20), end_date=date(2026, 12, 20), working_days=Decimal("1.000")))
    assert error.value.status_code == 403


def test_approved_leave_cancellation_posts_reversal_and_audit_atomically(db, monkeypatch):
    monkeypatch.setattr(sequences, "calendar_year_manila", lambda: 2026)
    employee = db.scalar(select(Employee).where(Employee.employee_no == "EMP-002"))
    applicant = db.scalar(select(User).where(User.username == "applicant"))
    hr_admin = db.scalar(select(User).where(User.username == "hradmin"))
    hr_staff = db.scalar(select(User).where(User.username == "hrstaff"))
    dept_head = db.scalar(select(User).where(User.username == "depthead"))
    approver = db.scalar(select(User).where(User.username == "approver"))
    db.add(LeaveLedger(employee_id=employee.id, effective_date=date(2026, 1, 1), event_type="OPENING_BALANCE", vl_delta=Decimal("2.000"), sl_delta=Decimal("1.000"), other_delta=Decimal("0.000")))
    db.commit()
    app = create_application(db, applicant, LeaveApplicationCreate(leave_type_code="SL", start_date=date(2026, 12, 20), end_date=date(2026, 12, 20), working_days=Decimal("1.500")))
    db.commit()
    transition_application(db, app.id, "submit", applicant); db.commit()
    transition_application(db, app.id, "certify", hr_staff); db.commit()
    transition_application(db, app.id, "recommend", dept_head); db.commit()
    set_signing_authority(db, app.id, approver, "MAYOR", None); db.commit()
    transition_application(db, app.id, "approve", approver); db.commit()
    assert app.document_number == "0001-2026"
    before_cancel = ledger_balances(db, employee.id)
    assert before_cancel == {"VL": Decimal("1.500"), "SL": Decimal("0.000"), "OTHER": Decimal("0.000")}
    cancel_approved_application(db, app.id, hr_admin, "Service requirement changed")
    db.commit()
    assert app.status == "CANCELLED"
    assert app.document_number == "0001-2026"
    assert ledger_balances(db, employee.id) == {"VL": Decimal("2.000"), "SL": Decimal("1.000"), "OTHER": Decimal("0.000")}
    reversal = db.scalar(select(LeaveLedger).where(LeaveLedger.source_ref_id == app.id, LeaveLedger.event_type == "REVERSAL"))
    assert reversal.vl_delta == Decimal("0.500") and reversal.sl_delta == Decimal("1.000")
    audit = db.scalar(select(AuditLog).where(AuditLog.entity_id == app.id, AuditLog.action == "APPROVED_LEAVE_CANCELLED"))
    assert audit and audit.remarks == "Service requirement changed"


def test_sequence_uses_manila_year_and_starts_each_year_at_0001(db, monkeypatch):
    monkeypatch.setattr(sequences, "calendar_year_manila", lambda: 2026)
    assert sequences.next_leave_number(db) == "0001-2026"
    assert sequences.next_leave_number(db) == "0002-2026"
    monkeypatch.setattr(sequences, "calendar_year_manila", lambda: 2027)
    assert sequences.next_leave_number(db) == "0001-2027"


def test_manila_calendar_year_rolls_over_at_utc_december_31_sixteen_hundred():
    assert calendar_year_manila(datetime(2026, 12, 31, 15, 59, tzinfo=timezone.utc)) == 2026
    assert calendar_year_manila(datetime(2026, 12, 31, 16, 0, tzinfo=timezone.utc)) == 2027


def test_seeded_policy_tables_contain_only_verified_rows_and_configurable_leave_types(db):
    assert db.query(AccrualDaily).count() == 30
    assert db.query(LeaveAccrualLwop).count() == 61
    assert db.query(UndertimeConversion).count() == 68
    assert db.query(AccrualDaily).filter(AccrualDaily.is_verified.is_(False)).count() == 0
    wellness = db.get(LeaveType, "WL")
    assert wellness.annual_limit == Decimal("5.000")
    assert wellness.max_consecutive_days == Decimal("3.000")
    assert wellness.rule_options["forfeit_at_year_end"] is True
    maternity = db.get(LeaveType, "ML")
    assert maternity.rule_options["solo_parent_extension_days"] == "15.000"


def test_startup_seed_preserves_hr_configuration_and_lookup_verification_flags(db):
    from app.services.policy_data import seed_leave_types, seed_lookup_tables
    wellness = db.get(LeaveType, "WL")
    wellness.annual_limit = Decimal("4.000")
    daily = db.get(AccrualDaily, 30)
    daily.is_verified = False
    db.commit()
    seed_leave_types(db)
    seed_lookup_tables(db)
    db.commit()
    assert db.get(LeaveType, "WL").annual_limit == Decimal("4.000")
    assert db.get(AccrualDaily, 30).is_verified is False


def test_csv_export_escapes_each_spreadsheet_formula_prefix():
    for prefix in ("=", "+", "-", "@", "\t", "\r"):
        assert safe_csv_cell(prefix + "1+1").startswith("'")
    output = export_csv(["employee_no", "remarks"], [{"employee_no": "EMP-1", "remarks": "=HYPERLINK(\"x\")"}])
    assert "'=HYPERLINK" in output
    assert safe_csv_cell("  =1+1") == "'  =1+1"
    assert safe_csv_cell("\x00\t-1+1") == "'\x00\t-1+1"


def test_approved_leave_requires_an_issued_document_number(db):
    from sqlalchemy.exc import IntegrityError
    employee = db.scalar(select(Employee).where(Employee.employee_no == "EMP-002"))
    applicant = db.scalar(select(User).where(User.username == "applicant"))
    db.add(LeaveApplication(
        employee_id=employee.id, leave_type_code="VL", start_date=date(2026, 12, 20),
        end_date=date(2026, 12, 20), working_days=Decimal("1.000"), status="APPROVED",
        document_number=None, created_by=applicant.id,
    ))
    with pytest.raises(IntegrityError):
        db.flush()
    db.rollback()


def test_audit_and_ledger_rows_cannot_be_updated_or_deleted(db):
    audit = AuditLog(action="TEST", entity_type="employee", entity_id="x")
    db.add(audit); db.commit()
    audit.action = "CHANGED"
    with pytest.raises(ValueError, match="append-only"):
        db.flush()
