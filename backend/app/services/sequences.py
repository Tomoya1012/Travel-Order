from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.orm import Session

from app.core.clock import calendar_year_manila
from app.models import DocumentSequence


def next_leave_number(session: Session) -> str:
    year = calendar_year_manila()
    dialect = session.get_bind().dialect.name
    values = {"doc_type": "LEAVE", "scope_key": "MUNICIPALITY", "calendar_year": year, "last_value": 0}
    if dialect == "postgresql":
        session.execute(pg_insert(DocumentSequence).values(**values).on_conflict_do_nothing(index_elements=["doc_type", "scope_key", "calendar_year"]))
    elif dialect == "sqlite":
        session.execute(sqlite_insert(DocumentSequence).values(**values).on_conflict_do_nothing(index_elements=["doc_type", "scope_key", "calendar_year"]))
    else:
        if not session.get(DocumentSequence, ("LEAVE", "MUNICIPALITY", year)):
            session.add(DocumentSequence(**values))
            session.flush()
    sequence = session.execute(
        select(DocumentSequence).where(DocumentSequence.doc_type == "LEAVE", DocumentSequence.scope_key == "MUNICIPALITY", DocumentSequence.calendar_year == year).with_for_update()
    ).scalar_one()
    sequence.last_value += 1
    session.flush()
    return f"{sequence.last_value:04d}-{year}"
