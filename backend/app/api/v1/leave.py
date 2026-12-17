import csv
from datetime import date
from decimal import Decimal, InvalidOperation
from io import StringIO

from fastapi import APIRouter, Depends, File, HTTPException, UploadFile
from fastapi.responses import Response
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.api.v1.dependencies import ensure_employee_scope, scoped_employee_ids
from app.core.roles import Role, current_user, require_roles
from app.db.session import get_db
from app.models import AccrualDaily, AuditLog, Employee, LeaveAccrualLwop, LeaveApplication, LeaveLedger, LeaveType, UndertimeConversion, User
from app.schemas.leave import (
    ApplicationDecision, ApplicationOut, CalculatorRequest, CancellationRequest,
    LedgerEntryOut, LeaveApplicationCreate, LeaveTypePatch, MonthlyBatchRequest,
    SigningAuthorityRequest,
)
from app.services.csv_export import export_csv
from app.services.leave_calculator import calculate_leave_credits
from app.services.leave_service import (
    cancel_approved_application, close_monthly_batch, create_application,
    ledger_balances, preview_monthly_batch, set_signing_authority,
    transition_application,
)

router = APIRouter(tags=["leave"])


def _decimal_wire(value):
    if isinstance(value, Decimal):
        return format(value, ".3f")
    if isinstance(value, dict):
        return {key: _decimal_wire(item) for key, item in value.items()}
    if isinstance(value, list):
        return [_decimal_wire(item) for item in value]
    if isinstance(value, tuple):
        return [_decimal_wire(item) for item in value]
    return value


def _application_out(db: Session, app: LeaveApplication, actor: User) -> ApplicationOut:
    employee = db.get(Employee, app.employee_id)
    leave_type = db.get(LeaveType, app.leave_type_code)
    confidential = app.confidential_remarks if actor.employee_id == app.employee_id else None
    purpose = app.purpose if actor.employee_id == app.employee_id or not leave_type.confidential_remarks else "Confidential leave details"
    snapshot = app.certified_balance_snapshot if actor.employee_id == app.employee_id or actor.role in {"HR_STAFF", "HR_ADMIN", "SYSTEM_ADMIN"} else None
    cancellation_remarks = app.cancellation_remarks if actor.employee_id == app.employee_id or actor.role in {"HR_STAFF", "HR_ADMIN", "SYSTEM_ADMIN"} else None
    return ApplicationOut(
        id=app.id, employee_id=app.employee_id, employee_name=employee.full_name,
        leave_type_code=app.leave_type_code, leave_type_name=leave_type.name,
        start_date=app.start_date, end_date=app.end_date, working_days=app.working_days,
        purpose=purpose, confidential_remarks=confidential, status=app.status,
        document_number=app.document_number, certified_balance_snapshot=snapshot,
        signatory_name_snapshot=app.signatory_name_snapshot, signatory_title_snapshot=app.signatory_title_snapshot,
        cancellation_remarks=cancellation_remarks, created_at=app.created_at.isoformat(),
    )


@router.get("/leave-types")
def list_leave_types(db: Session = Depends(get_db), user: User = Depends(current_user)):
    rows = db.scalars(select(LeaveType).where(LeaveType.is_active.is_(True)).order_by(LeaveType.code)).all()
    return _decimal_wire([{"code": row.code, "name": row.name, "description": row.description, "annual_limit": row.annual_limit, "cumulative": row.cumulative, "deduction_pool": row.deduction_pool, "eligibility_statuses": row.eligibility_statuses, "attachment_required": row.attachment_required, "confidential_remarks": row.confidential_remarks, "max_consecutive_days": row.max_consecutive_days, "available_from_assumption": row.available_from_assumption, "rule_options": row.rule_options} for row in rows])


@router.patch("/leave-types/{leave_type_code}")
def update_leave_type(leave_type_code: str, payload: LeaveTypePatch, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    leave_type = db.get(LeaveType, leave_type_code)
    if not leave_type:
        raise HTTPException(404, "Leave type was not found.")
    updates = payload.model_dump(exclude_unset=True)
    before = {key: str(getattr(leave_type, key)) if getattr(leave_type, key) is not None else None for key in updates}
    for key, value in updates.items():
        setattr(leave_type, key, value)
    after = {key: str(getattr(leave_type, key)) if getattr(leave_type, key) is not None else None for key in updates}
    db.add(AuditLog(actor_id=user.id, action="LEAVE_TYPE_UPDATED", entity_type="leave_type", entity_id=leave_type.code, before_json=before, after_json=after))
    db.commit()
    return _decimal_wire({"code": leave_type.code, "name": leave_type.name, "annual_limit": leave_type.annual_limit, "cumulative": leave_type.cumulative, "deduction_pool": leave_type.deduction_pool, "eligibility_statuses": leave_type.eligibility_statuses, "attachment_required": leave_type.attachment_required, "confidential_remarks": leave_type.confidential_remarks, "max_consecutive_days": leave_type.max_consecutive_days, "available_from_assumption": leave_type.available_from_assumption, "rule_options": leave_type.rule_options})


@router.post("/leave/calculator")
def calculate(payload: CalculatorRequest, db: Session = Depends(get_db), user: User = Depends(current_user)):
    daily_rows = db.scalars(select(AccrualDaily).where(AccrualDaily.is_verified.is_(True))).all()
    lwop_rows = db.scalars(select(LeaveAccrualLwop).where(LeaveAccrualLwop.is_verified.is_(True))).all()
    conversion_rows = db.scalars(select(UndertimeConversion).where(UndertimeConversion.is_verified.is_(True))).all()
    try:
        return _decimal_wire(calculate_leave_credits(
            **payload.model_dump(),
            daily_table={row.service_days: row.earned_credit for row in daily_rows},
            lwop_table={row.lwop_days: row.monthly_credit for row in lwop_rows},
            hours_table={row.quantity: row.equivalent_day for row in conversion_rows if row.unit == "HOURS"},
            minutes_table={row.quantity: row.equivalent_day for row in conversion_rows if row.unit == "MINUTES"},
        ))
    except (LookupError, ValueError) as exc:
        raise HTTPException(422, str(exc)) from exc


@router.post("/applications", response_model=ApplicationOut, status_code=201)
def create_leave_application(payload: LeaveApplicationCreate, db: Session = Depends(get_db), user: User = Depends(current_user)):
    app = create_application(db, user, payload)
    db.commit()
    return _application_out(db, app, user)


@router.get("/applications", response_model=list[ApplicationOut])
def list_applications(db: Session = Depends(get_db), user: User = Depends(current_user)):
    query = select(LeaveApplication).order_by(LeaveApplication.created_at.desc())
    if user.role == "DEPT_HEAD":
        query = query.where(LeaveApplication.status != "DRAFT")
    ids = scoped_employee_ids(db, user)
    if ids is not None:
        query = query.where(LeaveApplication.employee_id.in_(ids)) if ids else query.where(LeaveApplication.employee_id == "")
    return [_application_out(db, app, user) for app in db.scalars(query).all()]


@router.post("/applications/{application_id}/submit", response_model=ApplicationOut)
def submit_application(application_id: str, db: Session = Depends(get_db), user: User = Depends(current_user)):
    app = transition_application(db, application_id, "submit", user)
    db.commit()
    return _application_out(db, app, user)


@router.post("/applications/{application_id}/certify", response_model=ApplicationOut)
def certify_application(application_id: str, payload: ApplicationDecision, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_STAFF, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    app = transition_application(db, application_id, "certify", user, payload.remarks)
    db.commit()
    return _application_out(db, app, user)


@router.post("/applications/{application_id}/recommend", response_model=ApplicationOut)
def recommend_application(application_id: str, payload: ApplicationDecision, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.DEPT_HEAD, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    candidate = db.get(LeaveApplication, application_id)
    if not candidate:
        raise HTTPException(404, "Leave application was not found.")
    ensure_employee_scope(db, user, candidate.employee_id)
    app = transition_application(db, application_id, "recommend", user, payload.remarks)
    db.commit()
    return _application_out(db, app, user)


@router.post("/applications/{application_id}/signing-authority", response_model=ApplicationOut)
def signing_authority(application_id: str, payload: SigningAuthorityRequest, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.APPROVER, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    app = set_signing_authority(db, application_id, user, payload.signatory_type, payload.custom_name)
    db.commit()
    return _application_out(db, app, user)


@router.post("/applications/{application_id}/approve", response_model=ApplicationOut)
def approve_application(application_id: str, payload: ApplicationDecision, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.APPROVER, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    app = transition_application(db, application_id, "approve", user, payload.remarks)
    db.commit()
    return _application_out(db, app, user)


@router.post("/applications/{application_id}/disapprove", response_model=ApplicationOut)
def disapprove_application(application_id: str, payload: ApplicationDecision, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.APPROVER, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    app = transition_application(db, application_id, "disapprove", user, payload.remarks)
    db.commit()
    return _application_out(db, app, user)


@router.post("/applications/{application_id}/cancel", response_model=ApplicationOut)
def cancel_application(application_id: str, payload: CancellationRequest, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_ADMIN))):
    app = cancel_approved_application(db, application_id, user, payload.cancellation_remarks)
    db.commit()
    return _application_out(db, app, user)


@router.get("/applications/{application_id}/print", response_model=ApplicationOut)
def printable_application(application_id: str, db: Session = Depends(get_db), user: User = Depends(current_user)):
    app = db.get(LeaveApplication, application_id)
    if not app or app.status != "APPROVED":
        raise HTTPException(404, "Only an approved leave application has a valid printable form.")
    ensure_employee_scope(db, user, app.employee_id)
    return _application_out(db, app, user)


@router.get("/employees/{employee_id}/ledger", response_model=list[LedgerEntryOut])
def employee_ledger(employee_id: str, db: Session = Depends(get_db), user: User = Depends(current_user)):
    ensure_employee_scope(db, user, employee_id)
    entries = db.scalars(select(LeaveLedger).where(LeaveLedger.employee_id == employee_id).order_by(LeaveLedger.effective_date, LeaveLedger.created_at, LeaveLedger.id)).all()
    can_view_remarks = user.employee_id == employee_id or user.role in {"HR_STAFF", "HR_ADMIN", "SYSTEM_ADMIN"}
    return [LedgerEntryOut(id=row.id, employee_id=row.employee_id, effective_date=row.effective_date, period_ym=row.period_ym, event_type=row.event_type, vl_delta=row.vl_delta, sl_delta=row.sl_delta, other_delta=row.other_delta, source_ref_id=row.source_ref_id, remarks=row.remarks if can_view_remarks else None, created_at=row.created_at.isoformat()) for row in entries]


@router.get("/employees/{employee_id}/balance")
def employee_balance(employee_id: str, db: Session = Depends(get_db), user: User = Depends(current_user)):
    ensure_employee_scope(db, user, employee_id)
    return _decimal_wire(ledger_balances(db, employee_id))


@router.get("/employees/{employee_id}/ledger.csv")
def export_employee_ledger(employee_id: str, db: Session = Depends(get_db), user: User = Depends(current_user)):
    ensure_employee_scope(db, user, employee_id)
    rows = db.scalars(select(LeaveLedger).where(LeaveLedger.employee_id == employee_id).order_by(LeaveLedger.effective_date, LeaveLedger.created_at)).all()
    can_view_remarks = user.employee_id == employee_id or user.role in {"HR_STAFF", "HR_ADMIN", "SYSTEM_ADMIN"}
    headers = ["effective_date", "period_ym", "event_type", "vl_delta", "sl_delta", "other_delta", "remarks"]
    content = export_csv(headers, [{"effective_date": r.effective_date, "period_ym": r.period_ym, "event_type": r.event_type, "vl_delta": r.vl_delta, "sl_delta": r.sl_delta, "other_delta": r.other_delta, "remarks": r.remarks if can_view_remarks else None} for r in rows])
    return Response(content, media_type="text/csv; charset=utf-8", headers={"Content-Disposition": f'attachment; filename="leave-ledger-{employee_id}.csv"'})


@router.post("/employees/opening-balances/import")
async def import_opening_balances(file: UploadFile = File(...), db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_STAFF, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    if not file.filename or not file.filename.lower().endswith(".csv"):
        raise HTTPException(415, "Upload a CSV file.")
    raw = await file.read()
    if len(raw) > 2_000_000:
        raise HTTPException(413, "CSV upload is larger than 2 MB.")
    try:
        text = raw.decode("utf-8-sig")
        reader = csv.DictReader(StringIO(text))
        required = {"employee_no", "cut_off_date", "vl", "sl"}
        if not reader.fieldnames or not required.issubset(set(reader.fieldnames)):
            raise ValueError("CSV columns required: employee_no, cut_off_date, vl, sl; optional: event_type, remarks.")
        parsed = list(reader)
        if not parsed:
            raise ValueError("CSV contains no opening balances.")
        inserted = []
        opening_seen: set[str] = set()
        for line_no, row in enumerate(parsed, start=2):
            employee = db.scalar(select(Employee).where(Employee.employee_no == (row.get("employee_no") or "").strip()))
            if not employee:
                raise ValueError(f"Row {line_no}: employee_no was not found.")
            db.execute(select(Employee.id).where(Employee.id == employee.id).with_for_update()).scalar_one()
            cut_off = date.fromisoformat((row.get("cut_off_date") or "").strip())
            vl = Decimal((row.get("vl") or "").strip())
            sl = Decimal((row.get("sl") or "").strip())
            if any(not value.is_finite() or abs(value) > Decimal("9999999.999") or value.as_tuple().exponent < -3 for value in (vl, sl)):
                raise ValueError(f"Row {line_no}: leave amounts must be finite, fit NUMERIC(10,3), and have at most three decimals.")
            event_type = (row.get("event_type") or "OPENING_BALANCE").strip().upper()
            remarks = (row.get("remarks") or "").strip() or None
            if event_type not in {"OPENING_BALANCE", "OPENING_ADJUSTMENT"}:
                raise ValueError(f"Row {line_no}: event_type must be OPENING_BALANCE or OPENING_ADJUSTMENT.")
            if event_type == "OPENING_BALANCE" and min(vl, sl) < 0:
                raise ValueError(f"Row {line_no}: opening balances must be non-negative.")
            if event_type == "OPENING_ADJUSTMENT" and not remarks:
                raise ValueError(f"Row {line_no}: OPENING_ADJUSTMENT requires remarks.")
            if event_type == "OPENING_ADJUSTMENT" and vl == 0 and sl == 0:
                raise ValueError(f"Row {line_no}: OPENING_ADJUSTMENT must change VL or SL.")
            if event_type == "OPENING_BALANCE":
                if employee.id in opening_seen or db.scalar(select(LeaveLedger.id).where(LeaveLedger.employee_id == employee.id, LeaveLedger.event_type == "OPENING_BALANCE")):
                    raise ValueError(f"Row {line_no}: an opening balance already exists; use OPENING_ADJUSTMENT with remarks.")
                opening_seen.add(employee.id)
            elif employee.id not in opening_seen and not db.scalar(select(LeaveLedger.id).where(LeaveLedger.employee_id == employee.id, LeaveLedger.event_type == "OPENING_BALANCE")):
                raise ValueError(f"Row {line_no}: OPENING_ADJUSTMENT requires an existing opening balance.")
            entry = LeaveLedger(employee_id=employee.id, effective_date=cut_off, event_type=event_type, vl_delta=vl, sl_delta=sl, actor_id=user.id, remarks=remarks)
            db.add(entry)
            db.add(AuditLog(actor_id=user.id, action=f"{event_type}_IMPORTED", entity_type="employee", entity_id=employee.id, after_json={"effective_date": cut_off.isoformat(), "vl_delta": f"{vl:.3f}", "sl_delta": f"{sl:.3f}"}, remarks=remarks))
            inserted.append({"employee_no": employee.employee_no, "event_type": event_type, "cut_off_date": cut_off.isoformat()})
        db.commit()
        return {"imported": len(inserted), "rows": inserted}
    except (UnicodeDecodeError, ValueError, InvalidOperation) as exc:
        db.rollback()
        raise HTTPException(422, str(exc)) from exc
    except IntegrityError as exc:
        db.rollback()
        raise HTTPException(409, "An opening balance was posted concurrently. Refresh the ledger and retry with an adjustment row if needed.") from exc


@router.post("/monthly-batches/preview")
def monthly_batch_preview(payload: MonthlyBatchRequest, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_STAFF, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    return _decimal_wire({"period_ym": payload.period_ym, "rows": preview_monthly_batch(db, payload.period_ym, payload.employees)})


@router.post("/monthly-batches/close")
def monthly_batch_close(payload: MonthlyBatchRequest, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_STAFF, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    rows = close_monthly_batch(db, payload.period_ym, payload.employees, user)
    db.commit()
    return _decimal_wire({"period_ym": payload.period_ym, "rows": rows})


@router.get("/audit-logs")
def audit_logs(db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    rows = db.scalars(select(AuditLog).order_by(AuditLog.created_at.desc()).limit(1000)).all()
    return [{"id": row.id, "actor_id": row.actor_id, "action": row.action, "entity_type": row.entity_type, "entity_id": row.entity_id, "before_json": row.before_json, "after_json": row.after_json, "remarks": row.remarks, "created_at": row.created_at.isoformat()} for row in rows]
