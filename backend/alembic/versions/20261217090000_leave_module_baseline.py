"""Isolated Leave Management PostgreSQL baseline.

Revision ID: 20261217090000
Revises:
"""
from alembic import op
import sqlalchemy as sa

revision = "20261217090000"
down_revision = None
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "departments",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("code", sa.String(32), nullable=False),
        sa.Column("name", sa.String(160), nullable=False),
        sa.Column("head_employee_id", sa.String(36), nullable=True),
        sa.Column("is_active", sa.Boolean(), nullable=False, server_default=sa.true()),
    )
    op.create_table(
        "employees",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("employee_no", sa.String(40), nullable=False),
        sa.Column("full_name", sa.String(200), nullable=False),
        sa.Column("department_id", sa.String(36), sa.ForeignKey("departments.id"), nullable=True),
        sa.Column("position_title", sa.String(160), nullable=False, server_default=""),
        sa.Column("salary_grade", sa.Integer(), nullable=True),
        sa.Column("employment_status", sa.String(24), nullable=False),
        sa.Column("date_hired", sa.Date(), nullable=False),
        sa.Column("separation_date", sa.Date(), nullable=True),
        sa.Column("biometric_user_id", sa.String(80), nullable=True, unique=True),
        sa.Column("is_active", sa.Boolean(), nullable=False, server_default=sa.true()),
        sa.Column("explicit_leave_rule", sa.String(300), nullable=True),
    )
    op.create_foreign_key("fk_departments_head_employee", "departments", "employees", ["head_employee_id"], ["id"])
    op.create_table(
        "users",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("email", sa.String(254), nullable=False),
        sa.Column("username", sa.String(80), nullable=False),
        sa.Column("password_hash", sa.String(255), nullable=False),
        sa.Column("employee_id", sa.String(36), sa.ForeignKey("employees.id"), nullable=True, unique=True),
        sa.Column("role", sa.String(24), nullable=False),
        sa.Column("is_active", sa.Boolean(), nullable=False, server_default=sa.true()),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
    )
    op.create_table(
        "document_sequences",
        sa.Column("doc_type", sa.String(24), primary_key=True),
        sa.Column("scope_key", sa.String(80), primary_key=True),
        sa.Column("calendar_year", sa.Integer(), primary_key=True),
        sa.Column("last_value", sa.Integer(), nullable=False, server_default="0"),
        sa.CheckConstraint("last_value >= 0", name="ck_document_sequence_nonnegative"),
    )
    op.create_table(
        "audit_logs",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("actor_id", sa.String(36), sa.ForeignKey("users.id"), nullable=True),
        sa.Column("action", sa.String(80), nullable=False),
        sa.Column("entity_type", sa.String(80), nullable=False),
        sa.Column("entity_id", sa.String(80), nullable=False),
        sa.Column("before_json", sa.JSON(), nullable=True),
        sa.Column("after_json", sa.JSON(), nullable=True),
        sa.Column("remarks", sa.Text(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
    )
    op.create_table(
        "leave_types",
        sa.Column("code", sa.String(12), primary_key=True),
        sa.Column("name", sa.String(100), nullable=False),
        sa.Column("description", sa.Text(), nullable=False, server_default=""),
        sa.Column("annual_limit", sa.Numeric(10, 3), nullable=True),
        sa.Column("cumulative", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("deduction_pool", sa.String(12), nullable=False, server_default="OTHER"),
        sa.Column("eligibility_statuses", sa.JSON(), nullable=False),
        sa.Column("attachment_required", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("confidential_remarks", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("max_consecutive_days", sa.Numeric(10, 3), nullable=True),
        sa.Column("available_from_assumption", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("rule_options", sa.JSON(), nullable=False),
        sa.Column("is_active", sa.Boolean(), nullable=False, server_default=sa.true()),
    )
    op.create_table(
        "leave_accrual_table_daily",
        sa.Column("service_days", sa.Integer(), primary_key=True),
        sa.Column("earned_credit", sa.Numeric(10, 3), nullable=False),
        sa.Column("is_verified", sa.Boolean(), nullable=False, server_default=sa.true()),
        sa.Column("source_note", sa.String(300), nullable=False),
        sa.CheckConstraint("service_days BETWEEN 1 AND 30", name="ck_accrual_daily_days"),
    )
    op.create_table(
        "leave_accrual_table_lwop",
        sa.Column("lwop_days", sa.Numeric(5, 2), primary_key=True),
        sa.Column("present_days", sa.Numeric(5, 2), nullable=False),
        sa.Column("monthly_credit", sa.Numeric(10, 3), nullable=False),
        sa.Column("is_verified", sa.Boolean(), nullable=False, server_default=sa.true()),
        sa.Column("source_note", sa.String(300), nullable=False),
    )
    op.create_table(
        "undertime_conversion_table",
        sa.Column("unit", sa.String(8), primary_key=True),
        sa.Column("quantity", sa.Integer(), primary_key=True),
        sa.Column("equivalent_day", sa.Numeric(10, 3), nullable=False),
        sa.Column("is_verified", sa.Boolean(), nullable=False, server_default=sa.true()),
        sa.Column("source_note", sa.String(300), nullable=False),
        sa.CheckConstraint("unit IN ('HOURS', 'MINUTES')", name="ck_undertime_unit"),
        sa.CheckConstraint("quantity > 0", name="ck_undertime_quantity"),
    )
    op.create_table(
        "leave_applications",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("employee_id", sa.String(36), sa.ForeignKey("employees.id"), nullable=False),
        sa.Column("leave_type_code", sa.String(12), sa.ForeignKey("leave_types.code"), nullable=False),
        sa.Column("start_date", sa.Date(), nullable=False),
        sa.Column("end_date", sa.Date(), nullable=False),
        sa.Column("working_days", sa.Numeric(10, 3), nullable=False),
        sa.Column("purpose", sa.Text(), nullable=False, server_default=""),
        sa.Column("confidential_remarks", sa.Text(), nullable=True),
        sa.Column("attachment_ref", sa.String(500), nullable=True),
        sa.Column("status", sa.String(20), nullable=False, server_default="DRAFT"),
        sa.Column("cancellation_remarks", sa.Text(), nullable=True),
        sa.Column("certified_balance_snapshot", sa.JSON(), nullable=True),
        sa.Column("signatory_type", sa.String(20), nullable=True),
        sa.Column("signatory_custom_name", sa.String(160), nullable=True),
        sa.Column("signatory_name_snapshot", sa.String(160), nullable=True),
        sa.Column("signatory_title_snapshot", sa.String(100), nullable=True),
        sa.Column("document_number", sa.String(16), nullable=True, unique=True),
        sa.Column("created_by", sa.String(36), sa.ForeignKey("users.id"), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        sa.CheckConstraint("working_days > 0", name="ck_leave_working_days_positive"),
        sa.CheckConstraint("signatory_type IS NULL OR signatory_type IN ('MAYOR', 'VICE_MAYOR', 'ACTING_MAYOR')", name="ck_leave_signatory_type"),
        sa.CheckConstraint("status <> 'APPROVED' OR document_number IS NOT NULL", name="ck_approved_leave_has_document_number"),
    )
    op.create_table(
        "leave_ledger",
        sa.Column("id", sa.String(36), primary_key=True),
        sa.Column("employee_id", sa.String(36), sa.ForeignKey("employees.id"), nullable=False),
        sa.Column("leave_type_code", sa.String(12), sa.ForeignKey("leave_types.code"), nullable=True),
        sa.Column("effective_date", sa.Date(), nullable=False),
        sa.Column("period_ym", sa.String(7), nullable=True),
        sa.Column("event_type", sa.String(28), nullable=False),
        sa.Column("vl_delta", sa.Numeric(10, 3), nullable=False, server_default="0.000"),
        sa.Column("sl_delta", sa.Numeric(10, 3), nullable=False, server_default="0.000"),
        sa.Column("other_delta", sa.Numeric(10, 3), nullable=False, server_default="0.000"),
        sa.Column("source_ref_id", sa.String(36), nullable=True),
        sa.Column("actor_id", sa.String(36), sa.ForeignKey("users.id"), nullable=True),
        sa.Column("remarks", sa.Text(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        sa.CheckConstraint("event_type IN ('OPENING_BALANCE','MONTHLY_ACCRUAL','LEAVE_USED','UNDERTIME_DEDUCTION','TARDINESS_DEDUCTION','FORCED_LEAVE_ADJ','LWOP_PRORATION','OPENING_ADJUSTMENT','REVERSAL')", name="ck_leave_ledger_event_type"),
    )

    indexes = {
        "departments": ("code",),
        "employees": ("employee_no", "full_name", "department_id", "employment_status"),
        "users": ("email", "username", "role"),
        "audit_logs": ("actor_id", "action", "entity_type", "entity_id", "created_at"),
        "leave_applications": ("employee_id", "leave_type_code", "start_date", "status"),
        "leave_ledger": ("employee_id", "effective_date", "period_ym", "event_type", "source_ref_id"),
    }
    unique_indexes = {"departments": {"code"}, "employees": {"employee_no"}, "users": {"email", "username"}}
    for table, columns in indexes.items():
        for column in columns:
            op.create_index(f"ix_{table}_{column}", table, [column], unique=column in unique_indexes.get(table, set()))
    op.create_index(
        "uq_ledger_opening_balance_once", "leave_ledger", ["employee_id"], unique=True,
        postgresql_where=sa.text("event_type = 'OPENING_BALANCE'"),
    )
    op.create_index(
        "uq_ledger_monthly_accrual", "leave_ledger", ["employee_id", "period_ym"], unique=True,
        postgresql_where=sa.text("event_type = 'MONTHLY_ACCRUAL' AND period_ym IS NOT NULL"),
    )
    op.create_index(
        "uq_ledger_monthly_event", "leave_ledger", ["employee_id", "period_ym", "event_type"], unique=True,
        postgresql_where=sa.text("event_type IN ('UNDERTIME_DEDUCTION','TARDINESS_DEDUCTION','LWOP_PRORATION') AND period_ym IS NOT NULL"),
    )
    op.execute("""CREATE OR REPLACE FUNCTION reject_leave_append_only_mutation() RETURNS trigger AS $$
    BEGIN
      RAISE EXCEPTION 'append-only records cannot be changed';
    END;
    $$ LANGUAGE plpgsql""")
    op.execute("CREATE TRIGGER leave_ledger_append_only BEFORE UPDATE OR DELETE ON leave_ledger FOR EACH ROW EXECUTE FUNCTION reject_leave_append_only_mutation()")
    op.execute("CREATE TRIGGER audit_logs_append_only BEFORE UPDATE OR DELETE ON audit_logs FOR EACH ROW EXECUTE FUNCTION reject_leave_append_only_mutation()")


def downgrade() -> None:
    op.execute("DROP TRIGGER IF EXISTS audit_logs_append_only ON audit_logs")
    op.execute("DROP TRIGGER IF EXISTS leave_ledger_append_only ON leave_ledger")
    op.execute("DROP FUNCTION IF EXISTS reject_leave_append_only_mutation()")
    op.drop_table("leave_ledger")
    op.drop_table("leave_applications")
    op.drop_table("undertime_conversion_table")
    op.drop_table("leave_accrual_table_lwop")
    op.drop_table("leave_accrual_table_daily")
    op.drop_table("leave_types")
    op.drop_table("audit_logs")
    op.drop_table("document_sequences")
    op.drop_table("users")
    op.drop_constraint("fk_departments_head_employee", "departments", type_="foreignkey")
    op.drop_table("employees")
    op.drop_table("departments")
