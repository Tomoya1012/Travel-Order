from calendar import monthrange
from datetime import date
from decimal import Decimal

from fastapi import HTTPException
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.clock import now_manila, today_manila
from app.models import (
    AccrualDaily, AuditLog, Employee, LeaveAccrualLwop, LeaveApplication,
    LeaveLedger, LeaveType, UndertimeConversion,
)
from app.services.leave_calculator import COVERED_STATUSES, ZERO, round_days
from app.services.sequences import next_leave_number

RESERVING_STATUSES = {"SUBMITTED", "HR_CERTIFIED", "RECOMMENDED"}
APPLICATION_TRANSITIONS = {
    "submit": ("DRAFT", "SUBMITTED"),
    "certify": ("SUBMITTED", "HR_CERTIFIED"),
    "recommend": ("HR_CERTIFIED", "RECOMMENDED"),
    "approve": ("RECOMMENDED", "APPROVED"),
    "disapprove": ("RECOMMENDED", "DISAPPROVED"),
}


def _audit(session: Session, actor_id: str | None, action: str, entity_type: str, entity_id: str, before: dict | None, after: dict | None, remarks: str | None = None) -> None:
    session.add(AuditLog(actor_id=actor_id, action=action, entity_type=entity_type, entity_id=entity_id, before_json=before, after_json=after, remarks=remarks))


def ledger_balances(session: Session, employee_id: str) -> dict[str, Decimal]:
    rows = session.scalars(select(LeaveLedger).where(LeaveLedger.employee_id == employee_id)).all()
    result = {"VL": ZERO, "SL": ZERO, "OTHER": ZERO}
    for row in rows:
        result["VL"] += row.vl_delta
        result["SL"] += row.sl_delta
        result["OTHER"] += row.other_delta
    return {key: round_days(value) for key, value in result.items()}


def _reserve_pending(session: Session, employee_id: str, exclude_id: str | None = None) -> dict[str, Decimal]:
    query = select(LeaveApplication, LeaveType).join(LeaveType, LeaveApplication.leave_type_code == LeaveType.code).where(
        LeaveApplication.employee_id == employee_id,
        LeaveApplication.status.in_(RESERVING_STATUSES),
    ).order_by(LeaveApplication.created_at, LeaveApplication.id)
    if exclude_id:
        query = query.where(LeaveApplication.id != exclude_id)
    reserved = {"VL": ZERO, "SL": ZERO, "OTHER": ZERO}
    balances = ledger_balances(session, employee_id)
    for app, leave_type in session.execute(query).all():
        remaining = app.working_days
        pool = leave_type.deduction_pool
        if pool == "SL":
            sl_available = max(balances["SL"] - reserved["SL"], ZERO)
            sl_part = min(remaining, sl_available)
            reserved["SL"] += sl_part
            remaining -= sl_part
            vl_available = max(balances["VL"] - reserved["VL"], ZERO)
            vl_part = min(remaining, vl_available)
            reserved["VL"] += vl_part
        elif pool in reserved:
            reserved[pool] += remaining
    return reserved


def _annual_usage(session: Session, employee_id: str, leave_type_code: str, year: int, exclude_id: str | None = None) -> Decimal:
    query = select(LeaveApplication).where(
        LeaveApplication.employee_id == employee_id,
        LeaveApplication.leave_type_code == leave_type_code,
        LeaveApplication.start_date >= date(year, 1, 1),
        LeaveApplication.start_date <= date(year, 12, 31),
        LeaveApplication.status.in_(("SUBMITTED", "HR_CERTIFIED", "RECOMMENDED", "APPROVED")),
    )
    if exclude_id:
        query = query.where(LeaveApplication.id != exclude_id)
    return sum((row.working_days for row in session.scalars(query).all()), ZERO)


def _validate_reservation(session: Session, application: LeaveApplication, leave_type: LeaveType) -> dict[str, Decimal]:
    session.execute(select(Employee.id).where(Employee.id == application.employee_id).with_for_update()).scalar_one()
    balances = ledger_balances(session, application.employee_id)
    reserved = _reserve_pending(session, application.employee_id, exclude_id=application.id)
    pool = leave_type.deduction_pool
    if pool == "VL":
        available = balances["VL"] - reserved["VL"]
        if leave_type.code == "FL" and balances["VL"] < Decimal("10.000"):
            raise HTTPException(409, "Mandatory Leave requires at least 10.000 posted VL credits.")
        if leave_type.code == "FL" and leave_type.annual_limit is not None:
            used = _annual_usage(session, application.employee_id, leave_type.code, application.start_date.year, exclude_id=application.id)
            available = min(available, leave_type.annual_limit - used)
    elif pool == "SL":
        available = balances["SL"] + balances["VL"] - reserved["SL"] - reserved["VL"]
    elif pool == "OTHER":
        available = Decimal("999999.000")
        if leave_type.annual_limit is not None:
            used = _annual_usage(session, application.employee_id, leave_type.code, application.start_date.year, exclude_id=application.id)
            available = leave_type.annual_limit - used
    else:
        available = Decimal("999999.000")
    if available < application.working_days:
        raise HTTPException(409, f"Insufficient available {pool} leave after pending reservations.")
    return balances


def create_application(session: Session, actor, payload) -> LeaveApplication:
    employee_id = payload.employee_id if actor.role in {"HR_STAFF", "HR_ADMIN", "SYSTEM_ADMIN"} and payload.employee_id else actor.employee_id
    if not employee_id:
        raise HTTPException(400, "This account is not linked to an employee record.")
    employee = session.get(Employee, employee_id)
    leave_type = session.get(LeaveType, payload.leave_type_code)
    if not employee or not employee.is_active:
        raise HTTPException(404, "Active employee record was not found.")
    if not leave_type or not leave_type.is_active:
        raise HTTPException(404, "Active leave type was not found.")
    if employee.employment_status not in leave_type.eligibility_statuses:
        if employee.employment_status not in {"JOB_ORDER", "COS"} or employee.explicit_leave_rule != "CSC_STANDARD_1_25":
            raise HTTPException(403, "This employment arrangement is not eligible under the configured leave type.")
    if leave_type.attachment_required and not payload.attachment_ref:
        raise HTTPException(422, "An attachment reference is required for this leave type.")
    if leave_type.code == "WL" and not payload.emergency_filing and (payload.start_date - today_manila()).days < 5:
        raise HTTPException(422, "Wellness Leave should be filed at least five calendar days before its start date unless this is an emergency.")
    effective_from = leave_type.rule_options.get("effective_from") if leave_type.available_from_assumption else None
    if effective_from and payload.start_date < date.fromisoformat(effective_from):
        raise HTTPException(422, f"{leave_type.name} is available starting {effective_from}.")
    if leave_type.max_consecutive_days and payload.working_days > leave_type.max_consecutive_days:
        raise HTTPException(422, f"This leave type allows at most {leave_type.max_consecutive_days:.3f} consecutive days.")
    app = LeaveApplication(
        employee_id=employee_id, leave_type_code=payload.leave_type_code,
        start_date=payload.start_date, end_date=payload.end_date,
        working_days=payload.working_days, purpose=payload.purpose,
        confidential_remarks=payload.confidential_remarks,
        attachment_ref=payload.attachment_ref, created_by=actor.id,
    )
    session.add(app)
    session.flush()
    _audit(session, actor.id, "LEAVE_APPLICATION_CREATED", "leave_application", app.id, None, {"status": app.status, "leave_type_code": app.leave_type_code})
    return app


def transition_application(session: Session, application_id: str, action: str, actor, remarks: str | None = None) -> LeaveApplication:
    if action not in APPLICATION_TRANSITIONS:
        raise HTTPException(400, "Unsupported application action.")
    app = session.execute(select(LeaveApplication).where(LeaveApplication.id == application_id).with_for_update()).scalar_one_or_none()
    if not app:
        raise HTTPException(404, "Leave application was not found.")
    current, next_status = APPLICATION_TRANSITIONS[action]
    if app.status != current:
        raise HTTPException(409, f"Cannot {action} an application in {app.status} status.")
    leave_type = session.get(LeaveType, app.leave_type_code)
    before = {"status": app.status}
    if action == "submit":
        if app.employee_id != actor.employee_id and actor.role not in {"HR_STAFF", "HR_ADMIN", "SYSTEM_ADMIN"}:
            raise HTTPException(403, "You can submit only your own application.")
        _validate_reservation(session, app, leave_type)
    if action == "certify":
        balances = _validate_reservation(session, app, leave_type)
        app.certified_balance_snapshot = {key.lower(): f"{value:.3f}" for key, value in balances.items()} | {"certified_at": now_manila().isoformat()}
    if action in {"approve", "disapprove"}:
        if action == "approve":
            if not app.signatory_type or not app.signatory_name_snapshot or not app.signatory_title_snapshot:
                raise HTTPException(409, "Set and snapshot the signing authority before approval.")
            balances = _validate_reservation(session, app, leave_type)
            reserved = _reserve_pending(session, app.employee_id, exclude_id=app.id)
            used_vl = used_sl = used_other = ZERO
            if leave_type.deduction_pool == "VL":
                used_vl = app.working_days
            elif leave_type.deduction_pool == "SL":
                available_sl = max(balances["SL"] - reserved["SL"], ZERO)
                used_sl = min(app.working_days, available_sl)
                used_vl = app.working_days - used_sl
            session.add(LeaveLedger(
                employee_id=app.employee_id, leave_type_code=app.leave_type_code,
                effective_date=app.start_date, period_ym=app.start_date.strftime("%Y-%m"),
                event_type="LEAVE_USED", vl_delta=-round_days(used_vl), sl_delta=-round_days(used_sl),
                other_delta=-round_days(used_other), source_ref_id=app.id, actor_id=actor.id,
                remarks=remarks,
            ))
            app.document_number = next_leave_number(session)
    app.status = next_status
    app.updated_at = now_manila()
    _audit(session, actor.id, f"LEAVE_APPLICATION_{next_status}", "leave_application", app.id, before, {"status": app.status, "document_number": app.document_number}, remarks)
    session.flush()
    return app


def set_signing_authority(session: Session, application_id: str, actor, signatory_type: str, custom_name: str | None) -> LeaveApplication:
    app = session.execute(select(LeaveApplication).where(LeaveApplication.id == application_id).with_for_update()).scalar_one_or_none()
    if not app or app.status not in {"HR_CERTIFIED", "RECOMMENDED"}:
        raise HTTPException(409, "Signing authority can be set only on a certified or recommended application.")
    if signatory_type == "ACTING_MAYOR":
        name = (custom_name or "").strip()
        if not name:
            raise HTTPException(422, "A custom name is required for an Acting Mayor.")
        title = "Acting Municipal Mayor"
    elif signatory_type == "MAYOR":
        from app.core.config import settings
        name, title = settings.mayor_name, "Municipal Mayor"
    else:
        from app.core.config import settings
        name, title = settings.vice_mayor_name, "Municipal Vice Mayor"
    if not name:
        raise HTTPException(409, "Configure the selected signatory name in the backend environment first.")
    before = {"signatory_type": app.signatory_type, "name": app.signatory_name_snapshot, "title": app.signatory_title_snapshot}
    app.signatory_type = signatory_type
    app.signatory_custom_name = custom_name if signatory_type == "ACTING_MAYOR" else None
    app.signatory_name_snapshot = name
    app.signatory_title_snapshot = title
    app.updated_at = now_manila()
    _audit(session, actor.id, "LEAVE_SIGNING_AUTHORITY_UPDATED", "leave_application", app.id, before, {"signatory_type": signatory_type, "name": name, "title": title})
    session.flush()
    return app


def cancel_approved_application(session: Session, application_id: str, actor, cancellation_remarks: str) -> LeaveApplication:
    app = session.execute(select(LeaveApplication).where(LeaveApplication.id == application_id).with_for_update()).scalar_one_or_none()
    if not app or app.status != "APPROVED":
        raise HTTPException(409, "Only an approved leave application can be cancelled.")
    if not cancellation_remarks.strip():
        raise HTTPException(422, "Cancellation remarks are required.")
    posted = session.scalars(select(LeaveLedger).where(LeaveLedger.source_ref_id == app.id, LeaveLedger.event_type == "LEAVE_USED")).all()
    if len(posted) != 1:
        raise HTTPException(409, "The approved application has no unique posted usage row.")
    original = posted[0]
    before = {"status": app.status, "document_number": app.document_number}
    app.status = "CANCELLED"
    app.cancellation_remarks = cancellation_remarks.strip()
    app.updated_at = now_manila()
    session.add(LeaveLedger(
        employee_id=app.employee_id, leave_type_code=app.leave_type_code,
        effective_date=today_manila(), period_ym=today_manila().strftime("%Y-%m"),
        event_type="REVERSAL", vl_delta=-original.vl_delta, sl_delta=-original.sl_delta,
        other_delta=-original.other_delta, source_ref_id=app.id, actor_id=actor.id,
        remarks=f"Cancellation reversal: {cancellation_remarks.strip()}",
    ))
    _audit(session, actor.id, "APPROVED_LEAVE_CANCELLED", "leave_application", app.id, before, {"status": app.status, "document_number": app.document_number}, cancellation_remarks.strip())
    session.flush()
    return app


def _lookup_tables(session: Session):
    daily = {row.service_days: row.earned_credit for row in session.scalars(select(AccrualDaily).where(AccrualDaily.is_verified.is_(True))).all()}
    lwop = {row.lwop_days: row.monthly_credit for row in session.scalars(select(LeaveAccrualLwop).where(LeaveAccrualLwop.is_verified.is_(True))).all()}
    hours = {row.quantity: row.equivalent_day for row in session.scalars(select(UndertimeConversion).where(UndertimeConversion.unit == "HOURS", UndertimeConversion.is_verified.is_(True))).all()}
    minutes = {row.quantity: row.equivalent_day for row in session.scalars(select(UndertimeConversion).where(UndertimeConversion.unit == "MINUTES", UndertimeConversion.is_verified.is_(True))).all()}
    return daily, lwop, hours, minutes


def _minutes_to_days(total_minutes: int, hours_table: dict[int, Decimal], minutes_table: dict[int, Decimal]) -> Decimal:
    if total_minutes < 0:
        raise HTTPException(422, "Attendance deduction minutes cannot be negative.")
    whole_days, rem_minutes = divmod(total_minutes, 480)
    hours, minutes = divmod(rem_minutes, 60)
    if 8 not in hours_table and whole_days:
        raise HTTPException(422, "No verified CSC conversion exists for eight hours.")
    result = hours_table[8] * whole_days if whole_days else ZERO
    if hours:
        if hours not in hours_table:
            raise HTTPException(422, "No verified CSC conversion exists for the supplied hours.")
        result += hours_table[hours]
    if minutes:
        if minutes not in minutes_table:
            raise HTTPException(422, "No verified CSC conversion exists for the supplied minutes.")
        result += minutes_table[minutes]
    return round_days(result)


def preview_monthly_batch(session: Session, period_ym: str, employees: list) -> list[dict]:
    year, month = (int(part) for part in period_ym.split("-"))
    month_start = date(year, month, 1)
    month_end = date(year, month, monthrange(year, month)[1])
    daily, lwop_table, hours_table, minutes_table = _lookup_tables(session)
    preview = []
    for item in employees:
        employee = session.get(Employee, item.employee_id)
        if not employee or not employee.is_active:
            raise HTTPException(404, f"Active employee {item.employee_id} was not found.")
        if employee.employment_status in {"JOB_ORDER", "COS"} and not employee.explicit_leave_rule:
            preview.append({"employee_id": employee.id, "employee_no": employee.employee_no, "full_name": employee.full_name, "eligible": False, "reason": "JO/COS has no configured contract leave rule; standard accrual is blocked."})
            continue
        if employee.employment_status in {"JOB_ORDER", "COS"} and employee.explicit_leave_rule != "CSC_STANDARD_1_25":
            preview.append({"employee_id": employee.id, "employee_no": employee.employee_no, "full_name": employee.full_name, "eligible": False, "reason": "Configured contract rule is not the supported CSC_STANDARD_1_25 rule; manual HR review is required."})
            continue
        if employee.employment_status not in COVERED_STATUSES and not employee.explicit_leave_rule:
            preview.append({"employee_id": employee.id, "employee_no": employee.employee_no, "full_name": employee.full_name, "eligible": False, "reason": "Employment arrangement has no configured accrual rule."})
            continue
        active_start = max(employee.date_hired, month_start)
        active_end = min(employee.separation_date or month_end, month_end)
        if active_end < active_start:
            preview.append({"employee_id": employee.id, "employee_no": employee.employee_no, "full_name": employee.full_name, "eligible": False, "reason": "No active service days in this month."})
            continue
        active_days = (active_end - active_start).days + 1
        if active_days == (month_end - month_start).days + 1:
            if 30 not in daily:
                raise HTTPException(422, "No verified CSC monthly accrual row exists for 30 service days.")
            monthly_credit = daily[30]
            lwop_key = item.lwop_days.quantize(Decimal("0.01"))
            if lwop_key != item.lwop_days or lwop_key not in lwop_table:
                raise HTTPException(422, f"{employee.employee_no}: LWOP must match an exact verified half-day CSC row.")
            lwop_adjustment = round_days(lwop_table[lwop_key] - monthly_credit)
        else:
            if item.lwop_days:
                raise HTTPException(422, f"{employee.employee_no}: partial-month service with LWOP needs HR manual review.")
            if active_days > 30 or active_days not in daily:
                raise HTTPException(422, f"{employee.employee_no}: no verified CSC service-day row for {active_days} active days.")
            monthly_credit = daily[active_days]
            lwop_adjustment = ZERO
        tardiness = _minutes_to_days(item.tardiness_minutes, hours_table, minutes_table)
        undertime = _minutes_to_days(item.undertime_minutes, hours_table, minutes_table)
        existing = session.scalar(select(LeaveLedger.id).where(LeaveLedger.employee_id == employee.id, LeaveLedger.period_ym == period_ym, LeaveLedger.event_type == "MONTHLY_ACCRUAL"))
        preview.append({
            "employee_id": employee.id, "employee_no": employee.employee_no, "full_name": employee.full_name,
            "eligible": True, "already_posted": bool(existing), "monthly_credit": round_days(monthly_credit),
            "lwop_adjustment": lwop_adjustment, "tardiness_days": tardiness, "undertime_days": undertime,
            "vl_net_delta": round_days(monthly_credit + lwop_adjustment - tardiness - undertime),
            "sl_net_delta": round_days(monthly_credit + lwop_adjustment), "reason": None,
        })
    return preview


def close_monthly_batch(session: Session, period_ym: str, employees: list, actor) -> list[dict]:
    preview = preview_monthly_batch(session, period_ym, employees)
    results = []
    for item, calculated in zip(employees, preview, strict=True):
        if not calculated["eligible"]:
            results.append(calculated)
            continue
        session.execute(select(Employee.id).where(Employee.id == item.employee_id).with_for_update()).scalar_one()
        already_posted = session.scalar(select(LeaveLedger.id).where(LeaveLedger.employee_id == item.employee_id, LeaveLedger.period_ym == period_ym, LeaveLedger.event_type == "MONTHLY_ACCRUAL"))
        if already_posted:
            results.append(calculated | {"already_posted": True, "posted": False})
            continue
        employee = session.get(Employee, item.employee_id)
        base_credit = calculated["monthly_credit"]
        session.add(LeaveLedger(
            employee_id=employee.id, effective_date=date.fromisoformat(f"{period_ym}-01"), period_ym=period_ym,
            event_type="MONTHLY_ACCRUAL", vl_delta=base_credit, sl_delta=base_credit,
            actor_id=actor.id, remarks=item.remarks or "Monthly leave accrual batch.",
        ))
        if calculated["lwop_adjustment"]:
            session.add(LeaveLedger(
                employee_id=employee.id, effective_date=date.fromisoformat(f"{period_ym}-01"), period_ym=period_ym,
                event_type="LWOP_PRORATION", vl_delta=calculated["lwop_adjustment"], sl_delta=calculated["lwop_adjustment"],
                actor_id=actor.id, remarks=item.remarks or "CSC monthly LWOP proration.",
            ))
        if calculated["tardiness_days"]:
            session.add(LeaveLedger(
                employee_id=employee.id, effective_date=date.fromisoformat(f"{period_ym}-01"), period_ym=period_ym,
                event_type="TARDINESS_DEDUCTION", vl_delta=-calculated["tardiness_days"],
                actor_id=actor.id, remarks=item.remarks or "Monthly tardiness attendance deduction.",
            ))
        if calculated["undertime_days"]:
            session.add(LeaveLedger(
                employee_id=employee.id, effective_date=date.fromisoformat(f"{period_ym}-01"), period_ym=period_ym,
                event_type="UNDERTIME_DEDUCTION", vl_delta=-calculated["undertime_days"],
                actor_id=actor.id, remarks=item.remarks or "Monthly undertime attendance deduction.",
            ))
        _audit(session, actor.id, "MONTHLY_LEAVE_BATCH_POSTED", "employee", employee.id, None, {"period_ym": period_ym, "vl": str(calculated["vl_net_delta"]), "sl": str(calculated["sl_net_delta"])})
        results.append(calculated | {"posted": True})
    session.flush()
    return results
