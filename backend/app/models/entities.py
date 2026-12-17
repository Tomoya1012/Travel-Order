from datetime import date, datetime
from decimal import Decimal
from uuid import uuid4

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    Date,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    JSON,
    Numeric,
    String,
    Text,
    UniqueConstraint,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.core.clock import now_manila
from app.db.base import Base


def new_id() -> str:
    return str(uuid4())


class Department(Base):
    __tablename__ = "departments"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    code: Mapped[str] = mapped_column(String(32), unique=True, index=True)
    name: Mapped[str] = mapped_column(String(160))
    head_employee_id: Mapped[str | None] = mapped_column(ForeignKey("employees.id", use_alter=True, name="fk_departments_head_employee"), nullable=True)
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)


class Employee(Base):
    __tablename__ = "employees"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    employee_no: Mapped[str] = mapped_column(String(40), unique=True, index=True)
    full_name: Mapped[str] = mapped_column(String(200), index=True)
    department_id: Mapped[str | None] = mapped_column(ForeignKey("departments.id"), nullable=True, index=True)
    position_title: Mapped[str] = mapped_column(String(160), default="", nullable=False)
    salary_grade: Mapped[int | None] = mapped_column(Integer, nullable=True)
    employment_status: Mapped[str] = mapped_column(String(24), index=True)
    date_hired: Mapped[date] = mapped_column(Date, nullable=False)
    separation_date: Mapped[date | None] = mapped_column(Date, nullable=True)
    biometric_user_id: Mapped[str | None] = mapped_column(String(80), unique=True, nullable=True)
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    explicit_leave_rule: Mapped[str | None] = mapped_column(String(300), nullable=True)


class User(Base):
    __tablename__ = "users"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    email: Mapped[str] = mapped_column(String(254), unique=True, index=True)
    username: Mapped[str] = mapped_column(String(80), unique=True, index=True)
    password_hash: Mapped[str] = mapped_column(String(255))
    employee_id: Mapped[str | None] = mapped_column(ForeignKey("employees.id"), nullable=True, unique=True)
    role: Mapped[str] = mapped_column(String(24), index=True)
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_manila, nullable=False)


class DocumentSequence(Base):
    __tablename__ = "document_sequences"
    doc_type: Mapped[str] = mapped_column(String(24), primary_key=True)
    scope_key: Mapped[str] = mapped_column(String(80), primary_key=True)
    calendar_year: Mapped[int] = mapped_column(Integer, primary_key=True)
    last_value: Mapped[int] = mapped_column(Integer, default=0, nullable=False)
    __table_args__ = (CheckConstraint("last_value >= 0", name="ck_document_sequence_nonnegative"),)


class AuditLog(Base):
    __tablename__ = "audit_logs"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    actor_id: Mapped[str | None] = mapped_column(ForeignKey("users.id"), nullable=True, index=True)
    action: Mapped[str] = mapped_column(String(80), index=True)
    entity_type: Mapped[str] = mapped_column(String(80), index=True)
    entity_id: Mapped[str] = mapped_column(String(80), index=True)
    before_json: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    after_json: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    remarks: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_manila, nullable=False, index=True)


class LeaveType(Base):
    __tablename__ = "leave_types"
    code: Mapped[str] = mapped_column(String(12), primary_key=True)
    name: Mapped[str] = mapped_column(String(100), nullable=False)
    description: Mapped[str] = mapped_column(Text, default="", nullable=False)
    annual_limit: Mapped[Decimal | None] = mapped_column(Numeric(10, 3), nullable=True)
    cumulative: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    deduction_pool: Mapped[str] = mapped_column(String(12), default="OTHER", nullable=False)
    eligibility_statuses: Mapped[list[str]] = mapped_column(JSON, default=list, nullable=False)
    attachment_required: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    confidential_remarks: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    max_consecutive_days: Mapped[Decimal | None] = mapped_column(Numeric(10, 3), nullable=True)
    available_from_assumption: Mapped[bool] = mapped_column(Boolean, default=False, nullable=False)
    rule_options: Mapped[dict] = mapped_column(JSON, default=dict, nullable=False)
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)


class AccrualDaily(Base):
    __tablename__ = "leave_accrual_table_daily"
    service_days: Mapped[int] = mapped_column(Integer, primary_key=True)
    earned_credit: Mapped[Decimal] = mapped_column(Numeric(10, 3), nullable=False)
    is_verified: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    source_note: Mapped[str] = mapped_column(String(300), nullable=False)
    __table_args__ = (CheckConstraint("service_days BETWEEN 1 AND 30", name="ck_accrual_daily_days"),)


class LeaveAccrualLwop(Base):
    __tablename__ = "leave_accrual_table_lwop"
    lwop_days: Mapped[Decimal] = mapped_column(Numeric(5, 2), primary_key=True)
    present_days: Mapped[Decimal] = mapped_column(Numeric(5, 2), nullable=False)
    monthly_credit: Mapped[Decimal] = mapped_column(Numeric(10, 3), nullable=False)
    is_verified: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    source_note: Mapped[str] = mapped_column(String(300), nullable=False)


class UndertimeConversion(Base):
    __tablename__ = "undertime_conversion_table"
    unit: Mapped[str] = mapped_column(String(8), primary_key=True)
    quantity: Mapped[int] = mapped_column(Integer, primary_key=True)
    equivalent_day: Mapped[Decimal] = mapped_column(Numeric(10, 3), nullable=False)
    is_verified: Mapped[bool] = mapped_column(Boolean, default=True, nullable=False)
    source_note: Mapped[str] = mapped_column(String(300), nullable=False)
    __table_args__ = (
        CheckConstraint("unit IN ('HOURS', 'MINUTES')", name="ck_undertime_unit"),
        CheckConstraint("quantity > 0", name="ck_undertime_quantity"),
    )


class LeaveApplication(Base):
    __tablename__ = "leave_applications"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    employee_id: Mapped[str] = mapped_column(ForeignKey("employees.id"), index=True)
    leave_type_code: Mapped[str] = mapped_column(ForeignKey("leave_types.code"), index=True)
    start_date: Mapped[date] = mapped_column(Date, index=True)
    end_date: Mapped[date] = mapped_column(Date)
    working_days: Mapped[Decimal] = mapped_column(Numeric(10, 3), nullable=False)
    purpose: Mapped[str] = mapped_column(Text, default="", nullable=False)
    confidential_remarks: Mapped[str | None] = mapped_column(Text, nullable=True)
    attachment_ref: Mapped[str | None] = mapped_column(String(500), nullable=True)
    status: Mapped[str] = mapped_column(String(20), default="DRAFT", index=True, nullable=False)
    cancellation_remarks: Mapped[str | None] = mapped_column(Text, nullable=True)
    certified_balance_snapshot: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    signatory_type: Mapped[str | None] = mapped_column(String(20), nullable=True)
    signatory_custom_name: Mapped[str | None] = mapped_column(String(160), nullable=True)
    signatory_name_snapshot: Mapped[str | None] = mapped_column(String(160), nullable=True)
    signatory_title_snapshot: Mapped[str | None] = mapped_column(String(100), nullable=True)
    document_number: Mapped[str | None] = mapped_column(String(16), unique=True, nullable=True)
    created_by: Mapped[str] = mapped_column(ForeignKey("users.id"))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_manila, nullable=False)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_manila, onupdate=now_manila, nullable=False)
    __table_args__ = (
        CheckConstraint("working_days > 0", name="ck_leave_working_days_positive"),
        CheckConstraint("signatory_type IS NULL OR signatory_type IN ('MAYOR', 'VICE_MAYOR', 'ACTING_MAYOR')", name="ck_leave_signatory_type"),
        CheckConstraint("status <> 'APPROVED' OR document_number IS NOT NULL", name="ck_approved_leave_has_document_number"),
    )


class LeaveLedger(Base):
    __tablename__ = "leave_ledger"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    employee_id: Mapped[str] = mapped_column(ForeignKey("employees.id"), index=True)
    leave_type_code: Mapped[str | None] = mapped_column(ForeignKey("leave_types.code"), nullable=True)
    effective_date: Mapped[date] = mapped_column(Date, index=True)
    period_ym: Mapped[str | None] = mapped_column(String(7), index=True, nullable=True)
    event_type: Mapped[str] = mapped_column(String(28), index=True)
    vl_delta: Mapped[Decimal] = mapped_column(Numeric(10, 3), default=Decimal("0.000"), nullable=False)
    sl_delta: Mapped[Decimal] = mapped_column(Numeric(10, 3), default=Decimal("0.000"), nullable=False)
    other_delta: Mapped[Decimal] = mapped_column(Numeric(10, 3), default=Decimal("0.000"), nullable=False)
    source_ref_id: Mapped[str | None] = mapped_column(String(36), nullable=True, index=True)
    actor_id: Mapped[str | None] = mapped_column(ForeignKey("users.id"), nullable=True)
    remarks: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_manila, nullable=False)
    __table_args__ = (
        CheckConstraint("event_type IN ('OPENING_BALANCE','MONTHLY_ACCRUAL','LEAVE_USED','UNDERTIME_DEDUCTION','TARDINESS_DEDUCTION','FORCED_LEAVE_ADJ','LWOP_PRORATION','OPENING_ADJUSTMENT','REVERSAL')", name="ck_leave_ledger_event_type"),
        Index("uq_ledger_opening_balance_once", "employee_id", unique=True, postgresql_where=text("event_type = 'OPENING_BALANCE'"), sqlite_where=text("event_type = 'OPENING_BALANCE'")),
        Index("uq_ledger_monthly_accrual", "employee_id", "period_ym", unique=True, postgresql_where=text("event_type = 'MONTHLY_ACCRUAL' AND period_ym IS NOT NULL"), sqlite_where=text("event_type = 'MONTHLY_ACCRUAL' AND period_ym IS NOT NULL")),
        Index("uq_ledger_monthly_event", "employee_id", "period_ym", "event_type", unique=True, postgresql_where=text("event_type IN ('UNDERTIME_DEDUCTION','TARDINESS_DEDUCTION','LWOP_PRORATION') AND period_ym IS NOT NULL"), sqlite_where=text("event_type IN ('UNDERTIME_DEDUCTION','TARDINESS_DEDUCTION','LWOP_PRORATION') AND period_ym IS NOT NULL")),
    )
