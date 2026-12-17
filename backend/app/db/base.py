from sqlalchemy.orm import DeclarativeBase
from sqlalchemy import event
from sqlalchemy.orm import Session


class Base(DeclarativeBase):
    pass


@event.listens_for(Session, "before_flush")
def reject_append_only_edits(session: Session, flush_context, instances) -> None:
    protected = {"leave_ledger", "audit_logs"}
    if any(getattr(row, "__tablename__", None) in protected for row in session.dirty | session.deleted):
        raise ValueError("Leave ledger and audit records are append-only.")
